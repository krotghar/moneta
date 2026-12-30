package app.moneta.sync.client.web

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * `BroadcastChannel`. The count is answered inside the message handler: timers of a hidden tab may sleep for a minute,
 * messages do not.
 */
class BroadcastTabs(unsent: () -> Long, private val answerMillis: Long = 300L) : BrowserTabs {
    private val changed = MutableStateFlow(0)
    override val changes: StateFlow<Int> = changed.asStateFlow()

    private var question = 0
    private var answers = 0L

    private val channel = openChannel(
        onChanged = { changed.value++ },
        unsent = { unsent().toDouble() },
        onAnswer = { asked, count -> if (asked == question) answers += count.toLong() },
    )

    override fun announce() = sayChanged(channel)

    override suspend fun unsentElsewhere(): Long {
        answers = 0
        ask(channel, ++question)
        delay(answerMillis)
        return answers
    }
}

// `page` tells apart the answers to questions of different tabs with the same number.
private fun openChannel(onChanged: () -> Unit, unsent: () -> Double, onAnswer: (Int, Double) -> Unit): JsAny = js(
    """{
    const page = Math.random().toString(36).slice(2);
    const channel = new BroadcastChannel('moneta.tabs');
    channel.onmessage = ({ data }) => {
        if (data.kind === 'changed') onChanged();
        if (data.kind === 'ask') channel.postMessage({ kind: 'answer', page: data.page, question: data.question, count: unsent() });
        if (data.kind === 'answer' && data.page === page) onAnswer(data.question, data.count);
    };
    return { page, channel };
}""",
)

private fun sayChanged(tabs: JsAny): Unit = js("{ tabs.channel.postMessage({ kind: 'changed' }); }")

private fun ask(tabs: JsAny, question: Int): Unit =
    js("{ tabs.channel.postMessage({ kind: 'ask', page: tabs.page, question: question }); }")
