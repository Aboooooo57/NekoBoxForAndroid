package io.nekohasekai.sagernet.dynamic

/** Decides what happens to the VPN tunnel when the running config stops. */
object KillSwitch {

    enum class Action {
        /** Close the tunnel: normal internet is back. */
        RELEASE,

        /** Keep the tunnel without a reader, which blocks traffic, until the next config takes over. */
        HOLD,

        /** Keep the tunnel without a reader until the user retries, picks another config or stops. */
        BLOCK,
    }

    /**
     * @param hasTunnel false in proxy-only mode or before the first tunnel exists
     * @param restart another config starts right after this one
     * @param failure the config stopped by itself; false for a deliberate stop
     * @param wasProtected traffic was already going through, or held by, a tunnel
     */
    fun onStop(
        enabled: Boolean,
        hasTunnel: Boolean,
        restart: Boolean,
        failure: Boolean,
        wasProtected: Boolean,
    ): Action = when {
        !enabled || !hasTunnel -> Action.RELEASE
        restart -> Action.HOLD
        failure && wasProtected -> Action.BLOCK
        else -> Action.RELEASE
    }
}
