package com.zyro.vpn.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.zyro.vpn.config.ConfigStore
import com.zyro.vpn.settings.SettingsStore

/**
 * Starts the VPN after boot only if: the user enabled it, a configuration exists, and VPN permission was already
 * granted (VpnService.prepare == null). Android never allows this receiver to show the permission dialog.
 * For the most reliable behaviour users can also enable system "Always-on VPN" for ZYRO.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!SettingsStore.get(ctx).state.value.startOnBoot) return
        if (ConfigStore.get(ctx).selected() == null) return
        if (VpnService.prepare(ctx) != null) return
        runCatching { ZyroVpnService.start(ctx) }
    }
}
