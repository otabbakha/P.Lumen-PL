package app.plumen.domain

import app.plumen.data.AppSettings

/**
 * Functions without a button: the car refused them, or its connected services do not include them.
 * The user can bring them all back and hide them again.
 */
object HiddenFunctions {
    fun hidden(st: AppSettings, missing: Set<String>): Set<String> = st.unsupported + (missing - st.keepShown)

    /** Brought back by the user and still shown. */
    fun shownAgain(st: AppSettings, missing: Set<String>): Set<String> = (st.unsupportedBefore + (missing intersect st.keepShown)) - st.unsupported

    fun show(st: AppSettings, missing: Set<String>): AppSettings =
        st.copy(unsupported = emptySet(), unsupportedBefore = st.unsupported, keepShown = st.keepShown + missing)

    /** As it was before [show], and without what the car refused since then. */
    fun hide(st: AppSettings): AppSettings =
        st.copy(unsupported = st.unsupported + st.unsupportedBefore, unsupportedBefore = emptySet(), keepShown = emptySet())
}
