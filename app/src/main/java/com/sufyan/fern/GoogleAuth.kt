package com.sufyan.fern

import android.app.Activity
import android.util.Base64
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import org.json.JSONObject

/**
 * Native Google sign-in through Android's Credential Manager.
 *
 * Needs an OAuth client in Google Cloud Console:
 *  - an "Android" client for package com.sufyan.fern + the signing SHA-1, and
 *  - a "Web application" client whose id is passed here as serverClientId.
 *
 * The client id can be baked in at build time (-PfernGoogleWebClientId=...) or saved
 * at runtime from the app's setup dialog.
 */
class GoogleAuth(private val activity: Activity) {

    suspend fun signIn(serverClientId: String): JSONObject? {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(serverClientId)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        val response = CredentialManager.create(activity)
            .getCredential(context = activity, request = request)

        val credential = response.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            val account = JSONObject()
            account.put("email", emailFromIdToken(google.idToken))
            account.put("name", google.displayName ?: "")
            account.put("picture", google.profilePictureUri?.toString() ?: "")
            account.put("idToken", google.idToken)
            return account
        }
        return null
    }

    /** Reads the email claim out of the ID token payload without verifying it. */
    private fun emailFromIdToken(idToken: String): String {
        return try {
            val parts = idToken.split(".")
            if (parts.size < 2) return ""
            val payload = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(payload, Charsets.UTF_8)).optString("email", "")
        } catch (e: Exception) {
            ""
        }
    }
}
