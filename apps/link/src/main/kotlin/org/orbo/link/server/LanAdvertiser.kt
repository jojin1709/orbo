package org.orbo.link.server

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.orbo.link.link.LinkLimits

/**
 * Advertises the LAN TCP listener as DNS-SD service `_orbolink._tcp.` through
 * Android NSD (mDNS). Best effort: if registration fails the LAN listener is
 * still reachable by address and the USB transport is unaffected; the failure
 * is only logged.
 */
class LanAdvertiser(
    context: Context,
    private val displayLabel: String,
    private val port: Int,
    private val deviceId: String,
) {
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private var listener: NsdManager.RegistrationListener? = null
    private var started = false
    private var stopped = false

    fun start() {
        if (nsd == null) return
        main.post {
            synchronized(lock) {
                if (started || stopped) return@post
                started = true
                val info = NsdServiceInfo().apply {
                    serviceName = displayLabel
                    serviceType = LinkLimits.LAN_SERVICE_TYPE
                    port = this@LanAdvertiser.port
                    setAttribute("v", LinkLimits.PROTOCOL_VERSION.toString())
                    setAttribute("id", deviceId)
                }
                val l = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                        Log.i(TAG, "LAN service registered as ${serviceInfo.serviceName}")
                    }

                    override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "LAN service registration failed: $errorCode")
                    }

                    override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                        Log.i(TAG, "LAN service unregistered")
                    }

                    override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "LAN service unregistration failed: $errorCode")
                    }
                }
                listener = l
                try {
                    nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
                } catch (e: Exception) {
                    listener = null
                    Log.w(TAG, "LAN service registration threw", e)
                }
            }
        }
    }

    /** Unregisters the service; safe to call more than once. */
    fun stop() {
        if (nsd == null) return
        main.post {
            val l = synchronized(lock) {
                stopped = true
                val current = listener
                listener = null
                current
            }
            if (l != null) {
                try {
                    nsd.unregisterService(l)
                } catch (e: Exception) {
                    Log.w(TAG, "LAN service unregistration threw", e)
                }
            }
        }
    }

    private companion object {
        const val TAG = "OrboLink"
    }
}
