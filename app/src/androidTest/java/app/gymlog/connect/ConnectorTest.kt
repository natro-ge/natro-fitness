package app.gymlog.connect

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Calls the connector the way Natro does, on the phone's real data. Every write is undone and checked back, so the
 * data ends as it started. Run: gradlew connectedDebugAndroidTest.
 */
@RunWith(AndroidJUnit4::class)
class ConnectorTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun call(op: String, args: JSONObject = JSONObject()): JSONObject {
        val out = ctx.contentResolver.call(Uri.parse("content://app.gymlog.connect"), op, args.toString(), null)!!
        out.getString("error")?.let { throw AssertionError("$op: $it") }
        return JSONObject(out.getString("result")!!)
    }

    private fun error(op: String, args: JSONObject): String? =
        ctx.contentResolver.call(Uri.parse("content://app.gymlog.connect"), op, args.toString(), null)!!.getString("error")

    @Test fun about() {
        val a = call("about")
        assertEquals(Connector.VERSION, a.getInt("version"))
        assertTrue(a.getJSONArray("ops").length() >= 16)
    }

    @Test fun reads() {
        val s = call("summary", JSONObject().put("weeks", 4))
        assertEquals(16, s.getJSONArray("muscles").length())
        assertTrue(s.getJSONObject("muscles".let { "sessions" }).getInt("count") >= 0)
        val h = call("history", JSONObject().put("limit", 2))
        assertTrue(h.getJSONArray("sessions").length() in 0..2)
        val e = call("exercises", JSONObject().put("query", "squat").put("limit", 5))
        assertTrue(e.getJSONArray("exercises").length() > 0)
        assertNotNull(call("live").get("running"))
        assertNotNull(call("plan").getString("split"))
        println("SUMMARY " + s.toString(1).take(4000))
    }

    @Test fun editSetThenUndo() {
        val sessions = call("history", JSONObject().put("limit", 1)).getJSONArray("sessions")
        if (sessions.length() == 0) return
        val set = sessions.getJSONObject(0).getJSONArray("sets").getJSONObject(0)
        val id = set.getLong("id")
        val edited = call("edit_set", JSONObject().put("set_id", id).put("reps", set.getInt("reps") + 1))
        assertEquals(set.getInt("reps") + 1, edited.getJSONObject("after").getInt("reps"))
        call("undo", JSONObject().put("token", edited.getLong("undo")))
        val back = call("history", JSONObject().put("limit", 1)).getJSONArray("sessions").getJSONObject(0)
            .getJSONArray("sets").getJSONObject(0)
        assertEquals(set.toString(), back.toString())
    }

    @Test fun limitThenUndo() {
        val before = call("summary").getJSONArray("limits").length()
        val added = call("add_limit", JSONObject().put("text", "connector test").put("days", 1))
        assertEquals(before + 1, added.getJSONArray("limits").length())
        call("undo", JSONObject().put("token", added.getLong("undo")))
        assertEquals(before, call("summary").getJSONArray("limits").length())
    }

    /** A lift with a strength baseline: its older sets are marked, and its progress starts at the baseline. */
    @Test fun strengthBaselines() {
        val lifts = call("summary", JSONObject().put("weeks", 52)).getJSONArray("lifts")
        for (i in 0 until lifts.length()) {
            val lift = lifts.getJSONObject(i)
            val from = lift.optString("counted_from").ifBlank { null }
            if (from != null) assertTrue(lift.getJSONObject("first").getString("date") >= from)
            val sessions = call("history", JSONObject().put("exercise_id", lift.getString("exercise_id")).put("limit", 60)).getJSONArray("sessions")
            for (j in 0 until sessions.length()) {
                val sets = sessions.getJSONObject(j).getJSONArray("sets")
                for (k in 0 until sets.length()) {
                    val set = sets.getJSONObject(k)
                    assertEquals(set.toString(), from != null && set.getString("at") < from, set.optBoolean("before_baseline"))
                }
            }
        }
    }

    @Test fun refusals() {
        assertTrue(error("nope", JSONObject())!!.contains("Unknown operation"))
        assertTrue(error("edit_set", JSONObject().put("set_id", -5))!!.contains("No set"))
        assertTrue(error("undo", JSONObject().put("token", 999_999))!!.contains("Nothing to undo"))
    }
}
