package com.ezhou.travelagent

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task

/**
 * The Drive Picker via Play Services, not AppAuth: the browser-URL picker redirects through
 * drive.google.com, which the installed Drive app claims as a verified App Link and swallows,
 * so the picker never renders. The client is identified by package + signing SHA-1, so no
 * client id is passed here.
 */
object DrivePicker {

    private const val SPREADSHEET_MIME = "application/vnd.google-apps.spreadsheet"
    private const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

    fun authorize(context: Context): Task<AuthorizationResult> {
        val request = AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER, "true")
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES, SPREADSHEET_MIME)
            .build()
        return Identity.getAuthorizationClient(context).authorize(request)
    }

    fun pickedSpreadsheetId(context: Context, data: Intent): String? {
        val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        return result.tokenResponseParams
            ?.getString("picked_file_ids")
            ?.split(",")
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
    }
}
