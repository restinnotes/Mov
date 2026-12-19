package moe.ouom.neriplayer.data.model

import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize

@Immutable
@Parcelize
data class NeteaseArtistSummary(
    val id: Long,
    val name: String
) : Parcelable
