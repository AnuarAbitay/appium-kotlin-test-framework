package io.github.january.appium.session

object MobileSessionHolder {

    private val currentSession =
        ThreadLocal<MobileSession>()

    fun set(session: MobileSession) {
        check(currentSession.get() == null) {
            "Mobile session has already been initialized " +
                    "for the current thread"
        }

        currentSession.set(session)
    }

    fun get(): MobileSession {
        return currentSession.get()
            ?: error(
                "No mobile session in this thread. Pages work only inside a test " +
                        "and its @BeforeEach/@AfterEach, in the test's own thread: " +
                        "not in @BeforeAll/@AfterAll, coroutines or other threads"
            )
    }

    fun isInitialized(): Boolean {
        return currentSession.get() != null
    }

    fun clear() {
        currentSession.remove()
    }
}