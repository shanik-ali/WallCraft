package com.promaxx.wallpaper.steam

// Steam login (QR, no password stored) + Wallpaper Engine Workshop download via JavaSteam.
// API usage below was checked against JavaSteam's own sources (QR sample, DepotDownloader,
// PubFileItem, IDownloadListener). NOT yet compiled or run on a device.
// Dependencies: in.dragonbra:javasteam, in.dragonbra:javasteam-depotdownloader,
// Bouncy Castle, zstd-jni (aar), xz, kotlinx-coroutines-android.

import android.content.Context
import com.promaxx.wallpaper.live.ProgressOps
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import `in`.dragonbra.javasteam.depotdownloader.DepotDownloader
import `in`.dragonbra.javasteam.depotdownloader.IDownloadListener
import `in`.dragonbra.javasteam.depotdownloader.data.DownloadItem
import `in`.dragonbra.javasteam.depotdownloader.data.PubFileItem
import `in`.dragonbra.javasteam.enums.EResult
import `in`.dragonbra.javasteam.steam.authentication.AuthSessionDetails
import `in`.dragonbra.javasteam.steam.authentication.IChallengeUrlChanged
import `in`.dragonbra.javasteam.steam.authentication.SteamAuthentication
import `in`.dragonbra.javasteam.steam.handlers.steamapps.License
import `in`.dragonbra.javasteam.steam.handlers.steamapps.callback.LicenseListCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.LogOnDetails
import `in`.dragonbra.javasteam.steam.handlers.steamuser.SteamUser
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOffCallback
import `in`.dragonbra.javasteam.steam.handlers.steamuser.callback.LoggedOnCallback
import `in`.dragonbra.javasteam.steam.steamclient.SteamClient
import `in`.dragonbra.javasteam.steam.steamclient.callbackmgr.CallbackManager
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.ConnectedCallback
import `in`.dragonbra.javasteam.steam.steamclient.callbacks.DisconnectedCallback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

const val WALLPAPER_ENGINE_APP_ID = 431960

// ---------- Login state the UI observes ----------

sealed interface SteamLoginState {
    data object Idle : SteamLoginState
    data object Connecting : SteamLoginState
    data class ShowQr(val url: String) : SteamLoginState   // render as QR; Steam refreshes it
    data class LoggedIn(val accountName: String) : SteamLoginState
    data class Failed(val message: String) : SteamLoginState
}

// ---------- Refresh token, encrypted with an Android Keystore key ----------

class TokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("steam_token", Context.MODE_PRIVATE)
    private val alias = "steam_refresh_token_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun save(accountName: String, refreshToken: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = c.doFinal(refreshToken.toByteArray())
        prefs.edit()
            .putString("account", accountName)
            .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(enc, Base64.NO_WRAP))
            .apply()
    }

    /** Returns (accountName, refreshToken) or null. */
    fun load(): Pair<String, String>? {
        val account = prefs.getString("account", null) ?: return null
        val iv = prefs.getString("iv", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            }
            account to String(c.doFinal(Base64.decode(token, Base64.NO_WRAP)))
        } catch (e: javax.crypto.AEADBadTagException) {
            clear(); null                                        // the stored token is damaged: it can never work again
        } catch (e: java.security.InvalidKeyException) {
            clear(); null                                        // the key was removed or invalidated for good
        } catch (e: IllegalArgumentException) {
            clear(); null                                        // not valid Base64: damaged
        } catch (e: Exception) {
            null     // a temporary keystore problem (locked device, keystore busy): keep the token and try again next time
        }
    }

    fun clear() = prefs.edit().clear().apply()
}

// ---------- Steam session: connect, QR / token login, license list ----------

class SteamSession(private val tokens: TokenStore, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<SteamLoginState>(SteamLoginState.Idle)
    val state: StateFlow<SteamLoginState> = _state

    val steamClient = SteamClient()
    private val manager = CallbackManager(steamClient)
    private val steamUser = steamClient.getHandler(SteamUser::class.java)!!

    @Volatile private var running = false
    @Volatile var licenses: List<License> = emptyList()
        private set
    private var accountName: String = ""

    init {
        // Subscribe once; start() may be called again after a failure.
        manager.subscribe(ConnectedCallback::class.java) { onConnected() }
        manager.subscribe(DisconnectedCallback::class.java) { onDisconnected() }
        manager.subscribe(LoggedOnCallback::class.java) { onLoggedOn(it) }
        manager.subscribe(LoggedOffCallback::class.java) { running = false }
        manager.subscribe(LicenseListCallback::class.java) { cb ->
            if (cb.result == EResult.OK) licenses = cb.licenseList
        }
    }

    fun start() {
        if (running) return
        running = true
        _state.value = SteamLoginState.Connecting

        // Connect and pump callbacks on one background thread (not the main thread), so nothing network-related runs on the UI thread.
        Thread({
            try { steamClient.connect() } catch (e: Exception) {
                running = false
                _state.value = SteamLoginState.Failed(e.message ?: "Couldn't connect")
                return@Thread
            }
            // Callbacks only fire while this loop runs.
            while (running) manager.runWaitCallbacks(1000L)
        }, "steam-callbacks").start()
    }

    private fun onConnected() {
        scope.launch(Dispatchers.IO) {
            try {
                val saved = tokens.load()
                if (saved != null) logOn(saved.first, saved.second) else qrLogin()
            } catch (e: Exception) {
                _state.value = SteamLoginState.Failed(e.message ?: "Login failed")
                steamUser.logOff()
            }
        }
    }

    private suspend fun qrLogin() {
        val auth = SteamAuthentication(steamClient)
        val qr = auth.beginAuthSessionViaQR(AuthSessionDetails()).await()
        // Steam refreshes the challenge URL periodically; redraw the QR when it does.
        qr.challengeUrlChanged = IChallengeUrlChanged { s ->
            s?.let { _state.value = SteamLoginState.ShowQr(it.challengeUrl) }
        }
        _state.value = SteamLoginState.ShowQr(qr.challengeUrl)
        // Note from JavaSteam's sample: Steam drops the connection ~60s if nobody approves.
        val result = qr.pollingWaitForResult().await()
        tokens.save(result.accountName, result.refreshToken)
        logOn(result.accountName, result.refreshToken)
    }

    private fun logOn(account: String, refreshToken: String) {
        accountName = account
        steamUser.logOn(LogOnDetails().apply {
            username = account
            accessToken = refreshToken
            loginID = 149   // sample uses a non-zero id to avoid clashing with another client
        })
    }

    private fun onLoggedOn(cb: LoggedOnCallback) {
        if (cb.result == EResult.OK) {
            _state.value = SteamLoginState.LoggedIn(accountName)
        } else {
            tokens.clear() // stale/revoked token: next start() falls back to QR
            _state.value = SteamLoginState.Failed("Steam login failed: ${cb.result}")
            running = false
        }
    }

    private fun onDisconnected() {
        if (_state.value !is SteamLoginState.LoggedIn) {
            _state.value = SteamLoginState.Failed("Disconnected from Steam. Try again.")
        }
        running = false
    }

    fun logOut() {
        tokens.clear()
        steamUser.logOff()
        _state.value = SteamLoginState.Idle
    }
}

// ---------- Workshop download (Wallpaper Engine only) ----------

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(val percent: Float) : DownloadState   // 0f..1f
    data class Done(val dir: File) : DownloadState
    data class Failed(val message: String) : DownloadState
}

class WorkshopDownloader(private val session: SteamSession, private val root: File) {
    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state

    /** Workshop ID = the number after "?id=" in the item's URL. */
    suspend fun download(workshopId: Long): File = withContext(Dispatchers.IO) {
        // Always pass an absolute install dir: otherwise the library uses a relative path
        // under the process working directory, which isn't writable on Android.
        val dir = File(root, "workshop/$workshopId").apply { mkdirs() }
        val done = CompletableDeferred<Unit>()

        val listener = object : IDownloadListener {
            override fun onChunkCompleted(depotId: Int, depotPercentComplete: Float,
                                          compressedBytes: Long, uncompressedBytes: Long) {
                // Normalised, in case the library reports 0..100 instead of 0..1.
                _state.value = DownloadState.Running(ProgressOps.percent(depotPercentComplete) / 100f)
            }
            override fun onDownloadCompleted(item: DownloadItem) { done.complete(Unit) }
            override fun onDownloadFailed(item: DownloadItem, error: Throwable) {
                done.completeExceptionally(error)
            }
        }

        try {
            _state.value = DownloadState.Running(0f)
            DepotDownloader(session.steamClient, session.licenses).use { dd ->
                dd.addListener(listener)
                dd.add(PubFileItem(appId = WALLPAPER_ENGINE_APP_ID, pubFile = workshopId,
                                   installDirectory = dir.absolutePath))
                dd.finishAdding()
                done.await()
            }
            // The library logs some problems (unsupported item type, no manifest, no license)
            // without throwing, so verify that files actually arrived.
            if (dir.walkTopDown().none { it.isFile && !it.path.contains("/.DepotDownloader/") }) {
                throw IllegalStateException(
                    "Nothing was downloaded. The item may be an unsupported type, or this " +
                        "Steam account may not own Wallpaper Engine.")
            }
            _state.value = DownloadState.Done(dir)
            dir
        } catch (e: Exception) {
            _state.value = DownloadState.Failed(e.message ?: "Download failed")
            throw e
        }
    }
}
