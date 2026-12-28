package app.moneta.testing

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

private const val LIMIT_SECONDS = 120L

/** The test that never gave the thread of Swing back: the ones after it cannot run. */
@Volatile
private var stuck: String? = null

/** The whole test on the thread of Swing: Compose calls a scene back there by the real clock, whatever thread draws it. */
class SwingThreadRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            stuck?.let { throw AssertionError("The thread of Swing is still held by «$it»") }
            val done = CountDownLatch(1)
            val swing = AtomicReference<Thread>()
            var failure: Throwable? = null
            SwingUtilities.invokeLater {
                swing.set(Thread.currentThread())
                failure = runCatching { base.evaluate() }.exceptionOrNull()
                done.countDown()
            }
            if (!done.await(LIMIT_SECONDS, TimeUnit.SECONDS)) {
                stuck = description.displayName
                val thread = swing.get() ?: throw AssertionError("Not begun in $LIMIT_SECONDS seconds: the thread of Swing is busy")
                throw AssertionError("Not over in $LIMIT_SECONDS seconds, it stands here:").apply { stackTrace = thread.stackTrace }
            }
            failure?.let { throw it }
        }
    }
}
