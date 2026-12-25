package app.plumen.core

import java.util.Locale

/** The language of the app's texts: English on a phone set to a language the app does not have. Numbers and times keep the phone's own form. */
fun wordLocale(phone: Locale = Locale.getDefault()): Locale = if (phone.language in setOf("en", "de", "fr", "pt")) phone else Locale.UK
