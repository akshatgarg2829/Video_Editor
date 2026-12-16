package com.clipforge.app.testutil

import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.ExportProgress
import com.clipforge.app.domain.model.ExportResult
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.ExportRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Configurable auth double that records calls. */
class RecordingAuthRepository(
    signedIn: User? = null,
    var loginResult: Result<User> = Result.success(User("u", "Test User", "t@example.com")),
) : AuthRepository {
    private val user = MutableStateFlow(signedIn)
    override val currentUser: StateFlow<User?> = user
    val loginCalls = mutableListOf<Pair<String, String>>()
    val registerCalls = mutableListOf<Triple<String, String, String>>()
    var logoutCalls = 0

    override suspend fun login(email: String, password: String): Result<User> {
        loginCalls += email to password
        return loginResult.onSuccess { user.value = it }
    }

    override suspend fun register(name: String, email: String, password: String): Result<User> {
        registerCalls += Triple(name, email, password)
        return loginResult.onSuccess { user.value = it }
    }

    override suspend fun loginWith(provider: AuthProvider): Result<User> = loginResult.onSuccess { user.value = it }

    override suspend fun logout() {
        logoutCalls++
        user.value = null
    }

    /** What the startup session check answers. */
    var sessionCheck: SessionCheck = SessionCheck.Active

    override suspend fun checkSession(): SessionCheck {
        if (sessionCheck == SessionCheck.Expired) user.value = null
        return sessionCheck
    }
}

class FailingExportRepository(private val message: String) : ExportRepository {
    override suspend fun export(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit): Result<ExportResult> =
        Result.failure(IllegalStateException(message))
}
