package com.stoxsim.app

import android.app.Application
import com.stoxsim.app.data.EncryptedRefreshTokenStore
import com.stoxsim.app.data.StoxSimApi
import okhttp3.HttpUrl.Companion.toHttpUrl

class StoxSimApplication : Application() {
    // Share one session lock even if Android creates another activity/ViewModel in this process.
    internal val api by lazy {
        val origin = BuildConfig.API_BASE_URL.toHttpUrl()
        val storageSuffix = if (BuildConfig.PLAY_LICENSE_TEST) ".play_license_test.${origin.host}.${origin.port}" else ""
        StoxSimApi(EncryptedRefreshTokenStore(this, storageSuffix), origin)
    }
}
