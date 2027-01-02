import MonetaCompose
import SwiftUI
import UIKit

typealias ScrollLink = DesignsystemScrollLink
typealias RowAction = DesignsystemRowAction

/// A Compose view controller as it is, without a scroll of its own.
struct ComposeView: UIViewControllerRepresentable {
    let controller: UIViewController
    /// A drag that starts here does not move the sheet around it.
    var holdsSheet = false

    func makeUIViewController(context: Context) -> UIViewController {
        if holdsSheet, !(controller.view.gestureRecognizers ?? []).contains(where: { $0 is SheetHold }) {
            controller.view.addGestureRecognizer(SheetHold())
        }
        return controller
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// While a finger is on its view the drags around it are off: the swipe of a sheet takes a touch away once the finger slides
/// down by ten points. It neither lets another recognizer prevent it nor waits for one to fail.
private final class SheetHold: UIGestureRecognizer {
    private var held: [UIGestureRecognizer] = []

    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard held.isEmpty else { return }
        var outer = view?.superview
        while let view = outer {
            held += (view.gestureRecognizers ?? []).filter { $0 is UIPanGestureRecognizer && $0.isEnabled }
            outer = view.superview
        }
        held.forEach { $0.isEnabled = false }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { finish(event) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { finish(event) }

    /// The last finger is up.
    private func finish(_ event: UIEvent) {
        let left = event.touches(for: self)?.contains { $0.phase != .ended && $0.phase != .cancelled } ?? false
        if !left { state = .failed }
    }

    override func reset() {
        super.reset()
        held.forEach { $0.isEnabled = true }
        held = []
    }

    override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }
}

/// Compose content under a native scroll view: see `ScrollLink` on the Kotlin side.
struct ComposeScroll: UIViewControllerRepresentable {
    let controller: UIViewController
    let link: ScrollLink
    /// Room at the bottom taken by a native bar over the content.
    var bottom: CGFloat = 0
    /// Grows to send the list to its anchor.
    var returns = 0

    func makeUIViewController(context: Context) -> ComposeScrollController {
        let scroll = ComposeScrollController(content: controller, link: link)
        scroll.returns = returns
        return scroll
    }

    func updateUIViewController(_ controller: ComposeScrollController, context: Context) {
        controller.bottom = bottom
        if returns != controller.returns {
            controller.returns = returns
            controller.comeBack()
        }
    }
}

/// The pan of the list starts only when the finger moves mostly up or down: sideways belongs to the swipes of the rows.
private final class VerticalScrollView: UIScrollView {
    override func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
        guard recognizer === panGestureRecognizer else { return super.gestureRecognizerShouldBegin(recognizer) }
        let velocity = panGestureRecognizer.velocity(in: self)
        return abs(velocity.y) >= abs(velocity.x) && super.gestureRecognizerShouldBegin(recognizer)
    }
}

final class ComposeScrollController: UIViewController, UIScrollViewDelegate {
    private let link: ScrollLink
    private let scroll: UIScrollView = VerticalScrollView()
    private let content: UIViewController
    private var contentHeight = 0.0
    private var restingTop = 0.0

    var bottom: CGFloat = 0 {
        didSet { if bottom != oldValue { updateBottom() } }
    }

    var returns = 0
    /// On the way to the anchor after `comeBack`.
    private var returning = false

    /// The system keyboard over the content, without the home indicator.
    private var keyboard: CGFloat = 0

    init(content: UIViewController, link: ScrollLink) {
        self.content = content
        self.link = link
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func loadView() {
        scroll.delegate = self
        scroll.alwaysBounceVertical = true
        scroll.keyboardDismissMode = .interactive
        view = scroll
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        // SwiftUI may build this controller anew for the same screen: the content moves over.
        if content.parent != nil {
            content.willMove(toParent: nil)
            content.view.removeFromSuperview()
            content.removeFromParent()
        }
        addChild(content)
        content.view.backgroundColor = .clear
        // A field that takes the cursor at once is painted before Compose gives it a colour.
        content.view.tintColor = UIColor(named: "AccentColor")
        scroll.addSubview(content.view)
        content.didMove(toParent: self)
        setContentScrollView(scroll)
        scroll.addInteraction(UIContextMenuInteraction(delegate: self))
        NotificationCenter.default.addObserver(self, selector: #selector(keyboardMoved), name: UIResponder.keyboardWillChangeFrameNotification, object: nil)
        link.onContentHeight = { [weak self] height in
            guard let self, height.doubleValue != contentHeight else { return }
            contentHeight = height.doubleValue
            resize()
        }
        link.onScrollRequest = { [weak self] offset, animated in
            guard let self else { return }
            link.standing = false
            scroll.setContentOffset(CGPoint(x: 0, y: offset.doubleValue - restingTop), animated: animated.boolValue)
        }
        link.onAdjust = { [weak self] offset in
            guard let self else { return }
            scroll.contentOffset.y = offset.doubleValue - restingTop
        }
        link.onStand = { [weak self] in DispatchQueue.main.async { if self?.link.standing == true { self?.stand() } } }
        link.onHold = { [weak self] hold in
            self?.scroll.panGestureRecognizer.isEnabled = !hold.boolValue
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        pin()
        resize()
        if link.standing { stand() }
    }

    override func viewSafeAreaInsetsDidChange() {
        super.viewSafeAreaInsetsDidChange()
        updateInsets()
    }

    /// The Compose view stays in the window while the scroll view moves under it.
    private func pin() {
        content.view.frame = CGRect(origin: scroll.contentOffset, size: scroll.bounds.size)
    }

    private func resize() {
        // A short list still lets its anchor come to the top.
        let least = link.anchorTop > 0 ? link.anchorTop + scroll.bounds.height - scroll.adjustedContentInset.top - scroll.adjustedContentInset.bottom : 0
        let size = CGSize(width: scroll.bounds.width, height: max(contentHeight, least))
        if scroll.contentSize != size { scroll.contentSize = size }
    }

    /// Right under the bar, whose large title has gone by then.
    private var anchorOffset: Double { link.anchorTop > 0 ? link.anchorTop - scroll.adjustedContentInset.top : -restingTop }

    private func stand() {
        guard scroll.bounds.height > 0 else { return }
        resize()
        if abs(scroll.contentOffset.y - anchorOffset) > 0.5 { scroll.contentOffset.y = anchorOffset } else { report() }
    }

    private func updateInsets() {
        let top = scroll.adjustedContentInset.top
        // The large title shrinks while the list scrolls: the list keeps the place it had under the full one.
        // Sent to its place by us, it gets there before the title has grown back.
        if top > restingTop || !link.standing && scroll.contentOffset.y <= -top { restingTop = top }
        link.insets(top: restingTop, bottom: scroll.adjustedContentInset.bottom)
        report()
        if link.standing { stand() }
    }

    private func updateBottom() {
        let inset = max(bottom, keyboard)
        scroll.contentInset.bottom = inset
        scroll.verticalScrollIndicatorInsets.bottom = inset
    }

    @objc private func keyboardMoved(_ notification: Notification) {
        guard let window = view.window, let frame = (notification.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? NSValue)?.cgRectValue else { return }
        let covered = view.convert(view.bounds, to: window).maxY - window.convert(frame, from: window.screen.coordinateSpace).minY
        keyboard = max(0, covered - view.safeAreaInsets.bottom)
        updateBottom()
        guard keyboard > 0, link.revealsEnd else { return }
        let end = scroll.contentSize.height + scroll.adjustedContentInset.bottom - scroll.bounds.height
        if end > scroll.contentOffset.y { scroll.setContentOffset(CGPoint(x: 0, y: end), animated: true) }
    }

    private func report() { link.scrolled(offset: scroll.contentOffset.y + restingTop) }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        pin()
        report()
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) {
        returning = false
        link.standing = false
        link.onDragStart()
    }

    /// The first touch of the status bar goes to the anchor, one more to the very top.
    func scrollViewShouldScrollToTop(_ scrollView: UIScrollView) -> Bool {
        let stood = link.standing || abs(scroll.contentOffset.y - anchorOffset) < 1
        link.standing = false
        guard link.anchorTop > 0, !stood else { return true }
        scroll.setContentOffset(CGPoint(x: 0, y: anchorOffset), animated: true)
        return false
    }

    /// A tab touched again: the system itself sends the list to the very top, past `scrollViewShouldScrollToTop`; ours comes after.
    func comeBack() {
        DispatchQueue.main.async { [self] in
            guard link.anchorTop > 0 else { return }
            returning = abs(scroll.contentOffset.y - anchorOffset) > 1
            link.standing = !returning
            scroll.setContentOffset(CGPoint(x: 0, y: anchorOffset), animated: true)
        }
    }

    /// The large title has gone on the way, and the anchor lies a little further.
    func scrollViewDidEndScrollingAnimation(_ scrollView: UIScrollView) {
        guard returning else { return }
        returning = false
        link.standing = true
        stand()
    }

    func scrollViewDidChangeAdjustedContentInset(_ scrollView: UIScrollView) { updateInsets() }
}

/// The system menu of a held row: Compose tells which row it is and what it can do.
extension ComposeScrollController: UIContextMenuInteractionDelegate {
    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configurationForMenuAtLocation location: CGPoint) -> UIContextMenuConfiguration? {
        let point = view.convert(location, to: content.view)
        guard let menu = link.menuAt(y: point.y) else { return nil }
        link.onDragStart()
        let row = CGRect(x: 16, y: menu.top, width: content.view.bounds.width - 32, height: menu.height)
        let configuration = UIContextMenuConfiguration(identifier: NSValue(cgRect: row), previewProvider: nil) { _ in
            UIMenu(children: menu.actions.map { action in
                UIAction(title: action.title, image: MtFont.image(action.symbol), attributes: action.destructive ? .destructive : []) { _ in action.run() }
            })
        }
        return configuration
    }

    func contextMenuInteraction(_ interaction: UIContextMenuInteraction, configuration: UIContextMenuConfiguration, highlightPreviewForItemWithIdentifier identifier: any NSCopying) -> UITargetedPreview? {
        guard let row = (identifier as? NSValue)?.cgRectValue else { return nil }
        // The row is a part of one Metal view: its picture is lifted, not the view itself.
        guard let picture = content.view.resizableSnapshotView(from: row, afterScreenUpdates: false, withCapInsets: .zero) else { return nil }
        let parameters = UIPreviewParameters()
        parameters.visiblePath = UIBezierPath(roundedRect: CGRect(origin: .zero, size: row.size), cornerRadius: 26)
        parameters.backgroundColor = .secondarySystemGroupedBackground
        picture.frame = CGRect(origin: .zero, size: row.size)
        let center = content.view.convert(CGPoint(x: row.midX, y: row.midY), to: scroll)
        return UITargetedPreview(view: picture, parameters: parameters, target: UIPreviewTarget(container: scroll, center: center))
    }
}
