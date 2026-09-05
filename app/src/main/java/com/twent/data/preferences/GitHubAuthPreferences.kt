package com.twent.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.BuildConfig
import com.twent.data.auth.SignInRestoreManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.githubAuthDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "github_auth_preferences")

@Serializable
data class GitHubUser(
    @SerialName("id") val id: Long,
    @SerialName("login") val login: String,
    @SerialName("name") val name: String? = null,
    @SerialName("email") val email: String? = null,
    @SerialName("avatar_url") val avatarUrl: String,
    @SerialName("bio") val bio: String? = null,
    @SerialName("public_repos") val publicRepos: Int? = null,
    @SerialName("followers") val followers: Int? = null,
    @SerialName("following") val following: Int? = null
)

/**
 */
class GitHubAuthPreferences(private val context: Context) {

    companion object {
        // GitHub OAuthrelatedconfiguration
        val GITHUB_CLIENT_ID = BuildConfig.GITHUB_CLIENT_ID
        val GITHUB_CLIENT_SECRET = BuildConfig.GITHUB_CLIENT_SECRET
        const val GITHUB_SCOPE = "public_repo,user:email,read:user"
        const val GITHUB_REDIRECT_URI = "twent://github-oauth-callback"
        
        // authenticaterelatedkey
        private val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        private val ACCESS_TOKEN = stringPreferencesKey("access_token")
        private val TOKEN_TYPE = stringPreferencesKey("token_type")
        private val TOKEN_EXPIRES_AT = longPreferencesKey("token_expires_at")
        private val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        private val USER_INFO = stringPreferencesKey("user_info")
        private val LAST_LOGIN_TIME = longPreferencesKey("last_login_time")
        
        @Volatile
        private var INSTANCE: GitHubAuthPreferences? = null
        
        fun getInstance(context: Context): GitHubAuthPreferences {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: GitHubAuthPreferences(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val json = Json { 
        ignoreUnknownKeys = true
        isLenient = true
    }

    // loginstateFlow
    val isLoggedInFlow: Flow<Boolean> = context.githubAuthDataStore.data.map { preferences ->
        preferences[IS_LOGGED_IN] ?: false
    }

    val accessTokenFlow: Flow<String?> = context.githubAuthDataStore.data.map { preferences ->
        preferences[ACCESS_TOKEN]
    }

    // userinformationFlow
    val userInfoFlow: Flow<GitHubUser?> = context.githubAuthDataStore.data.map { preferences ->
        val userInfoJson = preferences[USER_INFO]
        if (userInfoJson != null) {
            try {
                json.decodeFromString<GitHubUser>(userInfoJson)
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
    }

    val lastLoginTimeFlow: Flow<Long> = context.githubAuthDataStore.data.map { preferences ->
        preferences[LAST_LOGIN_TIME] ?: 0L
    }

    /**
     * saveauthenticateinformation
     */
    suspend fun saveAuthInfo(
        accessToken: String,
        tokenType: String = "bearer",
        expiresIn: Long? = null,
        refreshToken: String? = null,
        userInfo: GitHubUser
    ) {
        context.githubAuthDataStore.edit { preferences ->
            preferences[IS_LOGGED_IN] = true
            preferences[ACCESS_TOKEN] = accessToken
            preferences[TOKEN_TYPE] = tokenType
            preferences[USER_INFO] = json.encodeToString(userInfo)
            preferences[LAST_LOGIN_TIME] = System.currentTimeMillis()
            
            expiresIn?.let {
                preferences[TOKEN_EXPIRES_AT] = System.currentTimeMillis() + (it * 1000)
            }
            
            refreshToken?.let {
                preferences[REFRESH_TOKEN] = it
            }
        }
        // Zero-Tap Sign-In: mint/update the restore key after every login.
        SignInRestoreManager.ensureRestoreKey(context, userInfo.login)
    }

    /**
     * updateuserinformation
     */
    suspend fun updateUserInfo(userInfo: GitHubUser) {
        context.githubAuthDataStore.edit { preferences ->
            preferences[USER_INFO] = json.encodeToString(userInfo)
        }
    }

    /**
     */
    suspend fun updateAccessToken(
        accessToken: String,
        tokenType: String = "bearer",
        expiresIn: Long? = null
    ) {
        context.githubAuthDataStore.edit { preferences ->
            preferences[ACCESS_TOKEN] = accessToken
            preferences[TOKEN_TYPE] = tokenType
            
            expiresIn?.let {
                preferences[TOKEN_EXPIRES_AT] = System.currentTimeMillis() + (it * 1000)
            }
        }
    }

    /**
     * checktokenyesnoexpired
     */
    suspend fun isTokenExpired(): Boolean {
        val preferences = context.githubAuthDataStore.data.first()
        val expiresAt = preferences[TOKEN_EXPIRES_AT] ?: return false
        return System.currentTimeMillis() >= expiresAt
    }

    /**
     */
    suspend fun getCurrentAccessToken(): String? {
        val preferences = context.githubAuthDataStore.data.first()
        return preferences[ACCESS_TOKEN]
    }

    /**
     * getcurrentuserinformation
     */
    suspend fun getCurrentUserInfo(): GitHubUser? {
        val preferences = context.githubAuthDataStore.data.first()
        val userInfoJson = preferences[USER_INFO]
        return if (userInfoJson != null) {
            try {
                json.decodeFromString<GitHubUser>(userInfoJson)
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
    }

    /**
     * checkyesnoalreadylogin
     */
    suspend fun isLoggedIn(): Boolean {
        val preferences = context.githubAuthDataStore.data.first()
        return preferences[IS_LOGGED_IN] ?: false
    }

    /**
     * logout
     */
    suspend fun logout() {
        context.githubAuthDataStore.edit { preferences ->
            preferences.clear()
        }
        // Zero-Tap Sign-In: a signed-out user must stay signed out on this device.
        SignInRestoreManager.clearRestoreKey(context)
    }

    /**
     */
    fun getAuthorizationUrl(): String {
        val state = generateRandomState()
        return "https://github.com/login/oauth/authorize?" +
                "client_id=$GITHUB_CLIENT_ID&" +
                "redirect_uri=$GITHUB_REDIRECT_URI&" +
                "scope=$GITHUB_SCOPE&" +
                "state=$state"
    }

    /**
     */
    private fun generateRandomState(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        return (1..32)
            .map { chars.random() }
            .joinToString("")
    }

    /**
     */
    suspend fun getAuthorizationHeader(): String? {
        val token = getCurrentAccessToken()
        return if (token != null) {
            "Bearer $token"
        } else {
            null
        }
    }
} 