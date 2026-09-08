package dev.piyush.paisa.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import dev.piyush.paisa.security.AppLock

/** Sends a balance enquiry to a bank. Nothing here runs without a user tap. */
object BalanceAsk {

    sealed class Result {
        object Sent : Result()
        data class Failed(val why: String) : Result()
    }

    fun canSendSms(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) ==
                PackageManager.PERMISSION_GRANTED

    fun canCall(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED

    /** Replaces {last4} so a bank that needs the account digits still works. */
    fun buildBody(cmd: BankCommand, account: Account): String =
        cmd.smsBody.replace("{last4}", account.last4).trim()

    fun sendSms(ctx: Context, cmd: BankCommand, account: Account): Result {
        if (!canSendSms(ctx)) return Result.Failed("SMS sending is not allowed yet")
        val to = cmd.smsTo.trim()
        if (to.isEmpty()) return Result.Failed("No number set for ${cmd.bank}")
        val body = buildBody(cmd, account)
        if (body.isEmpty()) return Result.Failed("No message set for ${cmd.bank}")
        return try {
            val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                ctx.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendTextMessage(to, null, body, null, null)
            Result.Sent
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Could not send the message")
        }
    }

    /**
     * Places the missed call. The bank cuts the call itself and texts the balance
     * back. This is free at every bank, so it is the better default.
     */
    fun missedCall(ctx: Context, cmd: BankCommand): Result {
        val n = cmd.callNumber.trim()
        if (n.isEmpty()) return Result.Failed("No call number set for ${cmd.bank}")
        val action = if (canCall(ctx)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return try {
            // The dialer takes over the screen, which would otherwise read as the
            // user leaving and lock the app behind them.
            AppLock.expectHandoff()
            ctx.startActivity(
                Intent(action, Uri.parse("tel:$n")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            Result.Sent
        } catch (e: Exception) {
            Result.Failed(e.message ?: "Could not place the call")
        }
    }
}
