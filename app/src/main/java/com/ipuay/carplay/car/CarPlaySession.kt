package com.ipuay.carplay.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

class CarPlaySession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        return CarPlayScreen(carContext)
    }
}
