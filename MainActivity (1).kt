package com.example.findmydevice

import android.Manifest.permission.*
import android.app.*
import android.bluetooth.BluetoothDevice
import android.content.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.LocationManager
import android.net.Uri
import android.os.*
import android.widget.*
import java.text.DateFormat
import java.util.Date

private fun prefs(c: Context) = c.getSharedPreferences("devices", Context.MODE_PRIVATE)
private fun time(t: Long) = DateFormat.getDateTimeInstance().format(Date(t))

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(
            arrayOf(BLUETOOTH_CONNECT, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, POST_NOTIFICATIONS), 1
        )
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        // Background location must be asked separately, after foreground location
        if (code == 1 && checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED &&
            checkSelfPermission(ACCESS_BACKGROUND_LOCATION) != PERMISSION_GRANTED
        ) requestPermissions(arrayOf(ACCESS_BACKGROUND_LOCATION), 2)
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    private fun show() {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 120, 40, 40)
        }
        val p = prefs(this)
        val ids = p.getStringSet("ids", emptySet()).orEmpty()
        if (ids.isEmpty()) list.addView(TextView(this).apply {
            text = "Earbuds/watch-a connect pannitu disconnect pannunga. Apram app-a thirumba open pannunga."
        })
        for (id in ids) list.addView(Button(this).apply {
            isAllCaps = false
            maxLines = 6
            ellipsize = null
            val pos = p.getString("$id.pos", null)
            val where = if (pos == null) "Location illa" else "Location: ${time(p.getLong("$id.posTime", 0))}"
            text = "${p.getString("$id.name", id)}\nDisconnected: ${time(p.getLong("$id.time", 0))}\n$where"
            setOnClickListener {
                if (pos == null) Toast.makeText(context, "Location save aagala", Toast.LENGTH_SHORT).show()
                else try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$pos?q=$pos")))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(context, "Maps app illa", Toast.LENGTH_SHORT).show()
                }
            }
        })
        setContentView(ScrollView(this).apply { addView(list) })
    }
}

class DisconnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
        val id = device.address
        val saved = prefs(context).getString("$id.name", id) ?: id
        val name = try { device.alias ?: device.name ?: saved } catch (e: SecurityException) { saved }

        val p = prefs(context)
        val ids = p.getStringSet("ids", emptySet()).orEmpty() + id
        // Remove the old location so it is never shown as the current one
        p.edit().putStringSet("ids", ids).putString("$id.name", name)
            .putLong("$id.time", System.currentTimeMillis())
            .remove("$id.pos").remove("$id.posTime").apply()

        notify(context, id, name)
        saveLocation(context, id, name)
    }

    private fun notify(c: Context, id: String, name: String, pos: String? = null) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("alert", "Disconnect alerts", NotificationManager.IMPORTANCE_HIGH)
        )
        val target = if (pos == null) Intent(c, MainActivity::class.java)
            else Intent(Intent.ACTION_VIEW, Uri.parse("geo:$pos?q=$pos"))
        val open = PendingIntent.getActivity(
            c, id.hashCode(), target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        nm.notify(id.hashCode(), Notification.Builder(c, "alert")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("$name disconnected")
            .setContentText(if (pos == null) "Location thedudhu..." else "Maps-la paakka tap pannunga")
            .setOnlyAlertOnce(true)
            .setContentIntent(open).setAutoCancel(true).build())
    }

    private fun saveLocation(c: Context, id: String, name: String) {
        val lm = c.getSystemService(LocationManager::class.java)
        val result = goAsync()
        val cancel = CancellationSignal()
        var done = false
        val handler = Handler(Looper.getMainLooper())
        fun finish() { if (!done) { done = true; result.finish() } }
        // A receiver has only a few seconds, so give up after 8
        handler.postDelayed({ cancel.cancel(); finish() }, 8000)
        try {
            lm.getCurrentLocation(LocationManager.FUSED_PROVIDER, cancel, c.mainExecutor) { loc ->
                if (loc != null) {
                    val pos = "${loc.latitude},${loc.longitude}"
                    prefs(c).edit().putString("$id.pos", pos)
                        .putLong("$id.posTime", System.currentTimeMillis()).apply()
                    notify(c, id, name, pos)
                }
                finish()
            }
        } catch (e: Exception) {
            finish()
        }
    }
}
