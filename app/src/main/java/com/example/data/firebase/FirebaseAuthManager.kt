package com.example.data.firebase

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class FirebaseAuthManager(private val context: Context) {

  private val auth: FirebaseAuth = Firebase.auth
  private val credentialManager = CredentialManager.create(context)

  private val _currentUser = MutableStateFlow<FirebaseUser?>(auth.currentUser)
  val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

  private val _isAuthenticating = MutableStateFlow(false)
  val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

  private val _authErrorMessage = MutableStateFlow<String?>(null)
  val authErrorMessage: StateFlow<String?> = _authErrorMessage.asStateFlow()

  private val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
    _currentUser.value = firebaseAuth.currentUser
  }

  init {
    auth.addAuthStateListener(authListener)
  }

  private fun resolveDefaultWebClientId(): String? {
    val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
  }

  fun attemptSilentAutoSignIn(scope: CoroutineScope) {
    if (auth.currentUser != null) {
      _currentUser.value = auth.currentUser
      return
    }

    val clientId = resolveDefaultWebClientId() ?: return

    val googleIdOption = GetGoogleIdOption.Builder()
      .setFilterByAuthorizedAccounts(true)
      .setServerClientId(clientId)
      .setAutoSelectEnabled(true)
      .build()

    val request = GetCredentialRequest.Builder()
      .addCredentialOption(googleIdOption)
      .build()

    scope.launch {
      try {
        val result = credentialManager.getCredential(context, request)
        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          val authResult = auth.signInWithCredential(authCredential).await()
          _currentUser.value = authResult.user
        }
      } catch (_: Exception) {
        // Silent sign-in failed or no credentials cached; user can sign in interactively
      }
    }
  }

  fun signInWithGoogle(
    activity: Activity,
    scope: CoroutineScope,
    onSuccess: (FirebaseUser) -> Unit = {},
    onError: (String) -> Unit = {}
  ) {
    val clientId = resolveDefaultWebClientId() ?: run {
      val msg = "Google Sign-In configuration missing: default_web_client_id not found"
      _authErrorMessage.value = msg
      onError(msg)
      return
    }

    _isAuthenticating.value = true
    _authErrorMessage.value = null

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
      .addCredentialOption(signInOption)
      .build()

    scope.launch {
      try {
        val result = try {
          credentialManager.getCredential(activity, request)
        } catch (_: NoCredentialException) {
          val fallbackOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(false)
            .build()
          val fallbackRequest = GetCredentialRequest.Builder()
            .addCredentialOption(fallbackOption)
            .build()
          credentialManager.getCredential(activity, fallbackRequest)
        }
        val credential = result.credential
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
          val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
          val authResult = auth.signInWithCredential(authCredential).await()
          _isAuthenticating.value = false
          val user = authResult.user
          if (user != null) {
            _currentUser.value = user
            onSuccess(user)
          }
        } else {
          _isAuthenticating.value = false
          val msg = "Unexpected credential returned by Google Identity"
          _authErrorMessage.value = msg
          onError(msg)
        }
      } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "Google Sign-In flow was cancelled by user: ${e.message}")
        _isAuthenticating.value = false
      } catch (e: NoCredentialException) {
        Log.w("Auth", "No Google account credential available on device: ${e.message}")
        _isAuthenticating.value = false
        val msg = "No Google account found on device. Add a Google account in Android Settings > Accounts and try again."
        _authErrorMessage.value = msg
        onError(msg)
      } catch (e: Exception) {
        Log.w("Auth", "Google Sign-In error: ${e.message}")
        _isAuthenticating.value = false
        val msg = e.localizedMessage ?: "Failed to sign in with Google"
        _authErrorMessage.value = msg
        onError(msg)
      }
    }
  }

  fun signOut(scope: CoroutineScope, onComplete: () -> Unit = {}) {
    scope.launch {
      withContext(NonCancellable) {
        try {
          credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
          Log.w("Auth", "Failed to clear credential state: ${e.message}")
        } finally {
          auth.signOut()
          _currentUser.value = null
          onComplete()
        }
      }
    }
  }
}
