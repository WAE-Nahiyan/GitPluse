package com.example

import android.app.Application

class GitDeckApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
