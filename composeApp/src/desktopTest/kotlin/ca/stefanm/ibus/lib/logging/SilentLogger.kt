package ca.stefanm.ibus.lib.logging

/** No-op [Logger] for unit tests that do not inspect log output. */
object SilentLogger : Logger {
    override fun v(tag: String, msg: String) {}
    override fun d(tag: String, msg: String) {}
    override fun i(tag: String, msg: String) {}
    override fun w(tag: String, msg: String) {}
    override fun e(tag: String, msg: String) {}
    override fun e(tag: String, msg: String, e: Throwable?) {}
}
