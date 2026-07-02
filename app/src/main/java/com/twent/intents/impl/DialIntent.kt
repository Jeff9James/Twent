package com.twent.intents.impl

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.twent.intents.AppIntent
import com.twent.intents.ParameterSpec
import androidx.core.net.toUri

class DialIntent : AppIntent {
    override val name: String = "Dial"

    override fun description(): String =
        "Open the phone dialer with the specified phone number prefilled (no call is placed)."

    override fun parametersSpec(): List<ParameterSpec> = listOf(
        ParameterSpec(
            name = "phone_number",
            type = "string",
            required = true,
            description = "The phone number to dial. Digits only or may include + and spaces."
        )
    )

    override fun buildIntent(context: Context, params: Map<String, Any?>): Intent? {
        val raw = params["phone_number"]?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val sanitized = raw.replace(" ", "")
        val uri = "tel:$sanitized".toUri()
        return Intent(Intent.ACTION_DIAL, uri)
    }
}