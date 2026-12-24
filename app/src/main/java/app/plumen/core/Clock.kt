package app.plumen.core

/** Now in epoch seconds, the unit of all stored times. */
fun nowSec(): Long = System.currentTimeMillis() / 1000
