package app.moneta.feature.backup.platform

import app.moneta.feature.backup.settings.FormTab

/** The address replaces the empty page: «Назад» does not lead to it. */
internal class BrowserFormTab(private val tab: JsAny) : FormTab.Taken {
    override fun show(url: String) = showInTab(tab, url)

    override fun close() = closeTab(tab)
}

/** An empty tab, cut off from this page: the form gets no access to it; `null` — the browser refused. */
internal fun openBlankTab(): JsAny? = js(
    """{
    const tab = window.open('', '_blank');
    if (!tab) return null;
    tab.opener = null;
    tab.document.title = 'moneta';
    tab.document.body.textContent = 'Открываем форму…';
    return tab;
}""",
)

private fun showInTab(tab: JsAny, url: String): Unit = js("{ if (!tab.closed) tab.location.replace(url); }")

private fun closeTab(tab: JsAny): Unit = js("{ tab.close(); }")
