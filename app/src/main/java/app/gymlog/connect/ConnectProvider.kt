package app.gymlog.connect

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Natro's way in: `contentResolver.call("content://app.gymlog.connect", op, argsJson, null)`, answered with a Bundle
 * holding "result" (JSON) or "error" (a message). Only apps signed with GymLog's key may call it
 * (app.gymlog.permission.CONNECT, protectionLevel signature). Each call runs on the main thread, where the screens
 * and the live session live, so what it changes shows at once.
 */
class ConnectProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val out = Bundle()
        try {
            val args = if (arg.isNullOrBlank()) JSONObject() else JSONObject(arg)
            val task = FutureTask { Connector.handle(method, args) }
            if (Looper.myLooper() == Looper.getMainLooper()) task.run() else Handler(Looper.getMainLooper()).post(task)
            out.putString("result", task.get(TIMEOUT_S, TimeUnit.SECONDS).toString())
        } catch (e: TimeoutException) {
            out.putString("error", "GymLog didn't answer in $TIMEOUT_S seconds.")
        } catch (e: java.util.concurrent.ExecutionException) {
            out.putString("error", message(e.cause ?: e))
        } catch (e: Exception) {
            out.putString("error", message(e))
        }
        return out
    }

    private fun message(e: Throwable): String = when (e) {
        is ConnectError -> e.message ?: "Refused."
        is org.json.JSONException -> "Bad arguments: ${e.message}"
        else -> "GymLog failed: ${e.message ?: e.javaClass.simpleName}"
    }

    // Not a table provider: only call() is used.
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "app.gymlog.connect"
        const val TIMEOUT_S = 10L
    }
}
