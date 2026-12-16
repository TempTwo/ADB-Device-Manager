package com.xu.adbpad.core

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    private fun sp(context: Context): SharedPreferences =
        context.getSharedPreferences("adbpad", Context.MODE_PRIVATE)

    fun savedDevices(context: Context): List<String> {
        val set = sp(context).getStringSet("devices", emptySet()) ?: emptySet()
        return set.toMutableList().also { it.sort() }
    }

    fun addDevice(context: Context, host: String) {
        val list = savedDevices(context).toMutableSet()
        list.add(host)
        sp(context).edit().putStringSet("devices", list).apply()
    }

    fun removeDevice(context: Context, host: String) {
        val list = savedDevices(context).toMutableSet()
        list.remove(host)
        sp(context).edit().putStringSet("devices", list).apply()
    }

    fun lastIp(context: Context): String = sp(context).getString("last_ip", "") ?: ""

    fun lastPort(context: Context): Int = sp(context).getInt("last_port", AdbManager.DEFAULT_PORT)

    fun saveLast(context: Context, ip: String, port: Int) {
        sp(context).edit().putString("last_ip", ip).putInt("last_port", port).apply()
    }
}
