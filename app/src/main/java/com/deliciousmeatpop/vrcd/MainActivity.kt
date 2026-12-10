package com.deliciousmeatpop.vrcd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.deliciousmeatpop.vrcd.shizuku.ShizukuManager
import com.deliciousmeatpop.vrcd.ui.AppShell
import com.deliciousmeatpop.vrcd.ui.theme.VrcdTheme
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ ->
            ShizukuManager.permissionRevision.value++
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VrcdTheme {
                AppShell()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    override fun onStop() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onStop()
    }
}
