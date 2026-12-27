package app.joshlabs.phonexfer.data

/**
 * A queued row is either a gallery item or a hand-picked document. Photos and
 * videos share the gallery kind: they travel the same endpoint, land in the same
 * inbox, and follow the same delete promise, so only the receiver has to tell
 * them apart.
 */
object ItemKind {
    const val PHOTO = "photo"
    const val FILE = "file"
}
