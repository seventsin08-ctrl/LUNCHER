package com.luncher.home

import android.app.Activity
import android.app.KeyguardManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * ODIN'S VAULT device-admin receiver. Its only policy is "force-lock" (lock the screen now). The
 * owner turns it on explicitly in Android's own "Device admin apps" screen and can remove it there
 * (or from Settings › ODIN'S VAULT › Permissions & status) at any time.
 */
class VaultAdminReceiver : DeviceAdminReceiver() {
    override fun onDisabled(context: Context, intent: Intent) {
        // Revoked: the Vault now reports "Setup required" (it re-reads this on every check).
        VaultSystem.changed?.invoke()
    }
    override fun onEnabled(context: Context, intent: Intent) { VaultSystem.changed?.invoke() }
}

/** Everything that asks Android: readiness, the lock itself, authentication and biometric status. */
object VaultSystem {
    /** Called when the lock permission is granted/revoked (the launcher rechecks). */
    var changed: (() -> Unit)? = null

    fun admin(ctx: Context) = ComponentName(ctx, VaultAdminReceiver::class.java)
    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    private fun km(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)

    fun deviceSecure(ctx: Context) = runCatching { km(ctx)?.isDeviceSecure == true }.getOrDefault(false)
    fun lockAuthorized(ctx: Context) = runCatching { dpm(ctx)?.isAdminActive(admin(ctx)) == true }.getOrDefault(false)
    /** The keyguard is up right now (the phone is locked). */
    fun keyguardLocked(ctx: Context) = runCatching { km(ctx)?.isKeyguardLocked == true }.getOrDefault(false)

    fun readiness(ctx: Context) = VaultReadiness(deviceSecure(ctx), lockAuthorized(ctx), VaultGate.enrolled(ctx))

    /** Android's "add device admin" screen with our explanation (the owner decides there). */
    fun requestLockPermission(act: Activity, req: Int) {
        val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(act))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "BLACKGATE lock system asks Android to lock the screen after the Home Screen has been unused for the time you choose. " +
                    "This only allows \"lock the screen\". Remove it any time in Settings › Security › Device admin apps.")
        runCatching { act.startActivityForResult(i, req) }
    }

    /** Gives the lock permission back (the owner asked to). */
    fun removeLockPermission(ctx: Context) = runCatching { dpm(ctx)?.removeActiveAdmin(admin(ctx)) }.isSuccess

    /**
     * Asks Android to lock the device now. Returns null on success or the honest reason it failed.
     * Success means Android accepted the request; the caller still confirms the keyguard state.
     */
    fun lockNow(ctx: Context): String? {
        if (!deviceSecure(ctx)) return "No screen lock is set, so locking wouldn't protect anything"
        if (!lockAuthorized(ctx)) return "The lock permission (device admin) is off or was removed"
        return try { dpm(ctx)!!.lockNow(); null }
        catch (e: SecurityException) { "Android refused the lock (${e.message ?: "security policy"})" }
        catch (e: Exception) { "The lock failed (${e.javaClass.simpleName})" }
    }

    // ------------------------------------------------------------ credentials & biometrics (status only)

    /** Opens Android's own screen-lock setup (PIN / pattern / password). Android owns the credential. */
    fun openScreenLockSetup(act: Activity, req: Int) {
        val tries = listOf(
            Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD),
            Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS))
        for (i in tries) if (runCatching { act.startActivityForResult(i, req) }.isSuccess) return
    }

    /** Opens Android's own biometric enrollment (face / fingerprint), whatever this phone offers. */
    fun openBiometricSetup(act: Activity, req: Int) {
        val tries = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= 30) tries += Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL).putExtra(
            android.provider.Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (Build.VERSION.SDK_INT >= 28) @Suppress("DEPRECATION") tries += Intent(android.provider.Settings.ACTION_FINGERPRINT_ENROLL)
        tries += Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
        for (i in tries) if (runCatching { act.startActivityForResult(i, req) }.isSuccess) return
    }

    fun hasFingerprintHardware(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
    fun hasFaceHardware(ctx: Context) = Build.VERSION.SDK_INT >= 29 && ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FACE)

    /**
     * What Android says about biometrics in general. It does not reliably say *which* (face or
     * fingerprint) is enrolled, so the Vault never claims more than this.
     */
    fun biometricStatus(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 29) return if (hasFingerprintHardware(ctx)) "Managed by Android" else "Not available"
        val bm = ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return "Not available"
        val code = if (Build.VERSION.SDK_INT >= 30)
            bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
        else @Suppress("DEPRECATION") bm.canAuthenticate()
        return when (code) {
            android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS -> "Enrolled"
            android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Not set up"
            android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Unavailable right now"
            android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No hardware"
            else -> "Unknown"
        }
    }

    // Note: Android's own authentication (BiometricPrompt with DEVICE_CREDENTIAL, confirm-credential)
    // is deliberately NOT used as proof for the Vault. The Vault has its own independent credential
    // (VaultGate / VaultCrypto); Android's PIN is never a fallback for it.
}
