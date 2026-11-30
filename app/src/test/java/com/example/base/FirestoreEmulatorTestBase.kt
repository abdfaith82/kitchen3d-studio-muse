package com.example.base

import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * Base for the Firestore/Auth emulator tests (audit F-05).
 *
 * These tests need the Firebase emulators running locally
 * (Firestore on 127.0.0.1:8085, Auth on 127.0.0.1:9099). They are
 * NOT part of the default CI suite: `app/build.gradle.kts` excludes
 * [com.example.data.remote.FirestoreKitchenRepositoryRuleTest] from the
 * normal `testDebugUnitTest` run. To run them:
 *
 *   1. Start the emulators: `firebase emulators:start --only firestore,auth`
 *      (project `demo-kitchen3d-studio`; see `FIRESTORE_EMULATOR_TESTS.md`).
 *   2. `gradle :app:testDebugUnitTest -PfirestoreEmulator=true`
 *      (the property flips the test filter to include ONLY this class).
 *
 * If the emulators are not reachable, [setupEmulator] skips every test
 * via [Assume] instead of failing or hanging — so even an accidental
 * direct run without emulators stays green. The coroutine wait loop in
 * the rule test additionally has an explicit 30 s timeout (it used to
 * loop forever until the Gradle task timeout killed the whole suite).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class FirestoreEmulatorTestBase {
    lateinit var db: FirebaseFirestore
    lateinit var auth: FirebaseAuth

    private val projectId = "demo-kitchen3d-studio"
    private lateinit var databaseId: String
    private val firestorePort = 8085
    private val authPort = 9099

    @Before
    fun setupEmulator() {
        ShadowLog.stream = System.out
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databaseId = context.getString(R.string.firestore_database_id)

        FirebaseApp.clearInstancesForTest()
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setProjectId(projectId)
                .setApplicationId("1:1234567890:android:1234567890")
                .setApiKey("fake-api-key-for-emulator")
                .build()
            FirebaseApp.initializeApp(context, options)
        }

        db = FirebaseFirestore.getInstance(databaseId)
        auth = FirebaseAuth.getInstance()

        try {
            db.useEmulator("127.0.0.1", firestorePort)
            auth.useEmulator("127.0.0.1", authPort)
        } catch (_: IllegalStateException) {
            // Emulator already configured on singleton instance
        }

        val settings = FirebaseFirestoreSettings.Builder()
            .setHost("127.0.0.1:$firestorePort")
            .setSslEnabled(false)
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            .build()
        db.firestoreSettings = settings

        // Phase E step 5 — skip (do not fail or hang) when the emulators
        // are not running. Without this, clearEmulatorData() below throws
        // on the first DELETE and the class fails every CI run that has no
        // emulator; with it, an accidental direct run just skips.
        Assume.assumeTrue(
            "Firestore/Auth emulators not reachable on 127.0.0.1:8085/9099 — " +
                "start them with `firebase emulators:start --only firestore,auth` " +
                "and run with -PfirestoreEmulator=true; skipping.",
            isPortOpen(firestorePort) && isPortOpen(authPort)
        )

        clearEmulatorData()
    }

    /** Quick TCP probe: true only when something listens on the port. */
    private fun isPortOpen(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 1000)
            true
        }
    } catch (_: Exception) {
        false
    }

    @After
    fun tearDownEmulator() {
        auth.signOut()
        clearEmulatorData()
        FirebaseApp.clearInstancesForTest()
    }

    protected suspend fun signInTestUser(
        email: String = "architect@kitchen3d.com",
        password: String = "Password123!"
    ): String = withContext(Dispatchers.IO) {
        val result = try {
            auth.createUserWithEmailAndPassword(email, password).await()
        } catch (_: Exception) {
            auth.signInWithEmailAndPassword(email, password).await()
        }
        result.user!!.uid
    }

    private fun clearEmulatorData() {
        val endpoints = listOf(
            "http://127.0.0.1:$firestorePort/emulator/v1/projects/$projectId/databases/$databaseId/documents",
            "http://127.0.0.1:$authPort/emulator/v1/projects/$projectId/accounts"
        )
        for (endpoint in endpoints) {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 2000
                readTimeout = 2000
            }
            try {
                val code = conn.responseCode
                check(code in 200..299) { "Failed to clear emulator at $endpoint (HTTP $code)" }
            } finally {
                conn.disconnect()
            }
        }
    }
}
