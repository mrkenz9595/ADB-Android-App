package com.example

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import org.conscrypt.Conscrypt
import java.security.Security

@HiltAndroidApp
class AdbManagerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Register Conscrypt security provider for full TLS 1.3 & RFC 5705 keying material export
        // required by Android 11+ Wireless Debugging pairing and STLS sessions.
        runCatching {
            if (Security.getProvider("Conscrypt") == null) {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            }
        }
    }
}
