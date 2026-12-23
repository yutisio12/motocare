package com.motocare.app.android

import android.app.Application
import com.motocare.app.di.initKoin
import com.motocare.app.platform.AndroidPlatform
import org.koin.android.ext.koin.androidContext

class MotoCareApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidPlatform.init(this)
        initKoin {
            androidContext(this@MotoCareApplication)
        }
    }
}
