package com.twent.data.model

import android.os.Parcel
import android.os.Parcelable
import com.twent.util.stream.Stream
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class ChatMessage(
        val sender: String, // "user" or "ai"
        var content: String = "",
        val timestamp: Long = System.currentTimeMillis(),
        val roleName: String = "", // rolefield
        val provider: String = "", // 
        val modelName: String = "", // modelname
        @Transient
        var contentStream: Stream<String>? =
                null // forStream<String>type，andEnhancedAIService.sendMessagebacktype
) : Parcelable {
    constructor(
            parcel: Parcel
    ) : this(
        parcel.readString() ?: "", 
        parcel.readString() ?: "", 
        parcel.readLong(),
        parcel.readString() ?: "",
        parcel.readString() ?: "",
        parcel.readString() ?: ""
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(sender)
        parcel.writeString(content)
        parcel.writeLong(timestamp)
        parcel.writeString(roleName)
        parcel.writeString(provider)
        parcel.writeString(modelName)
    }

    override fun describeContents(): Int {
        return 0
    }

    companion object CREATOR : Parcelable.Creator<ChatMessage> {
        override fun createFromParcel(parcel: Parcel): ChatMessage {
            return ChatMessage(parcel)
        }

        override fun newArray(size: Int): Array<ChatMessage?> {
            return arrayOfNulls(size)
        }
    }
}
