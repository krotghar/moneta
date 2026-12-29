import MonetaCompose
import SwiftUI
import UIKit

typealias ScrollLink = DesignsystemScrollLink
typealias RowAction = DesignsystemRowAction

/// A Compose view controller as it is, without a scroll of its own.
struct ComposeView: UIViewControllerRepresentable {
    let controller: UIViewController

    func makeUIViewController(context: Context) -> UIViewController { controller }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// Compose content under a native scroll view: see `ScrollLink` on the Kotlin side.
struct ComposeScroll: UIViewControllerRepresentable {
    let controller: UIViewController
    let link: ScrollLink
    /// Room at the bottom taken by a native bar over the content.
    var bottom: CGFloat = 0

    func makeUIViewController(context: Context) -> ComposeScrollController {
        ComposeScrollController(content: controller, link: link)
    }

    func updateUIViewController(_ controller: ComposeScrollController, context: Context) {
        controller.bottom = bottom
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
        didSet {
            guard bottom != oldValue else { return }
            scroll.contentInset.bottom = bottom
            scroll.verticalScrollIndicatorInsets.bottom = bottom
        }
    }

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
        addChild(content)
        content.view.backgroundColor = .clear
        scroll.addSubview(content.view)
        content.didMove(toParent: self)
        setContentScrollView(scroll)
        scroll.addInteraction(UIContextMenuInteraction(delegate: self))
        link.onContentHeight = { [weak self] height in
            guard let self, height.doubleValue != contentHeight else { return }
            contentHeight = height.doubleValue
            resize()
        }
        link.onScrollRequest = { [weak self] offset, animated in
            guard let self else { return }
            scroll.setContentOffset(CGPoint(x: 0, y: offset.doubleValue - restingTop), animated: animated.boolValue)
        }
        link.onHold = { [weak self] hold in
            self?.scroll.panGestureRecognizer.isEnabled = !hold.boolValue
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        pin()
        resize()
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
        let size = CGSize(width: scroll.bounds.width, height: contentHeight)
        if scroll.contentSize != size { scroll.contentSize = size }
    }

    private func updateInsets() {
        let top = scroll.adjustedContentInset.top
        // The large title shrinks while the list scrolls: the list keeps the place it had under the full one.
        if top > restingTop || scroll.contentOffset.y <= -top { restingTop = top }
        link.insets(top: restingTop, bottom: scroll.adjustedContentInset.bottom)
        report()
    }

    private func report() { link.scrolled(offset: scroll.contentOffset.y + restingTop) }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        pin()
        report()
    }

    func scrollViewWillBeginDragging(_ scrollView: UIScrollView) { link.onDragStart() }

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
                UIAction(title: action.title, image: UIImage(systemName: action.symbol), attributes: action.destructive ? .destructive : []) { _ in action.run() }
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
