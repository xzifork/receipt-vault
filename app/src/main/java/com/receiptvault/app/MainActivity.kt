package com.receiptvault.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    onScanClick = {
                        Toast.makeText(this, R.string.home_scan_not_ready, Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}
