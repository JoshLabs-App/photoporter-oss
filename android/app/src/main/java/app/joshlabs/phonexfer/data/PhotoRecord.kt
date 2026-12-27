package app.joshlabs.phonexfer.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "photos")
data class PhotoRecord(
    /** MediaStore `_ID` for photos; a stable negative key derived from the URI for files. */
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val displayName: String,
    val size: Long,
    val dateTaken: Long,
    val dateAdded: Long,
    val sha256: String?,
    val status: String,
    val lastError: String?,
    @ColumnInfo(defaultValue = ItemKind.PHOTO)
    val kind: String = ItemKind.PHOTO,
    /** Destination folder. Photos read theirs from MediaStore when they are sent. */
    @ColumnInfo(defaultValue = "")
    val album: String = "",
)
