package app.joshlabs.phonexfer.protocol

/**
 * The receiver always sits on a private address, so nothing here ever leaves
 * the local link — a hotspot host reads as cellular while its bytes stay on
 * its own subnet. Only a phone with no link at all has nowhere to send.
 */
fun networkAllowed(hasWifi: Boolean, hasCellular: Boolean): Boolean = hasWifi || hasCellular
