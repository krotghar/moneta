import MonetaCompose
import SwiftUI
import UIKit

/// A Compose list under a native scroll view: see `ScrollLink` on the Kotlin side.
struct ComposeScrollScreen: UIViewControllerRepresentable {
    let make: (ScrollLink) -> UIViewController

    func makeUIViewController(context: Context) -> ComposeScrollController { ComposeScrollController(make: make) }
    func updateUIViewController(_ controller: ComposeScrollController, context: Context) {}
}

final class ComposeScrollController: UIViewController, UIScrollViewDelegate {
    private let link = ScrollLink()
    private let scroll = UIScrollView()
    private let content: UIViewController
    private var contentHeight = 0.0
    private var restingTop = 0.0

    init(make: (ScrollLink) -> UIViewController) {
        content = make(link)
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func loadView() {
        scroll.delegate = self
        scroll.alwaysBounceVertical = true
        scroll.backgroundColor = .systemGroupedBackground
        view = scroll
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        addChild(content)
        content.view.backgroundColor = .clear
        scroll.addSubview(content.view)
        content.didMove(toParent: self)
        setContentScrollView(scroll)
        link.onContentHeight = { [weak self] height in
            self?.contentHeight = height.doubleValue
            self?.resize()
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
        scroll.contentSize = CGSize(width: scroll.bounds.width, height: contentHeight)
    }

    private func updateInsets() {
        // The title shrinks while the list scrolls: the list keeps the place of the full one.
        restingTop = max(restingTop, scroll.adjustedContentInset.top)
        link.insets(top: restingTop, bottom: scroll.adjustedContentInset.bottom)
        report()
    }

    private func report() { link.scrolled(offset: scroll.contentOffset.y + restingTop) }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        pin()
        report()
    }

    func scrollViewDidChangeAdjustedContentInset(_ scrollView: UIScrollView) { updateInsets() }
}
