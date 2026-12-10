package com.sovereignedge.waypoint.sync

import com.sovereignedge.waypoint.data.Entry
import com.sovereignedge.waypoint.data.Kind
import com.sovereignedge.waypoint.data.Source
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchupTest {
    private fun entry(id: Long, kind: Kind, category: String, title: String, done: Boolean = false) =
        Entry(id, kind, "", category, title, "", "", id.toInt(), if (done) 1L else 0L, Source.PACK, "", "")

    private val placed = listOf(
        entry(1, Kind.MISSION, "Prologue", "Prologue", done = true),
        entry(2, Kind.MISSION, "Chapter 1: A", "First"),
        entry(3, Kind.MISSION, "Chapter 1: A", "Second"),
        entry(4, Kind.MISSION, "Strangers & Freaks: Kirk", "Side job"),
        entry(5, Kind.MISSION, "Chapter 2: B", "Third"),
        entry(6, Kind.ROBBERY, "Illegal Operations", "Hideout one"),
    )
    private val rules = AchievementRule.parse(
        """[
          {"name": "End of One", "requirement": "Finish chapter 1.", "proves": {"mission": "Second"}},
          {"name": "It's a Start!", "requirement": "Finish the first mission.", "proves": {"mission": "First"}},
          {"name": "Clean Out", "requirement": "Rob a hideout.", "proves": {"entries": [{"kind": "ROBBERY", "title": "Hideout one"}, {"kind": "ROBBERY", "title": "Not in the guide"}]}},
          {"name": "Sharpshooter", "requirement": "Land 100 headshots.", "proves": null}
        ]""",
    )

    @Test fun aMissionAchievementTicksTheStoryUpToItButNotSideJobsOrWhatIsDone() {
        val plan = Catchup.plan(listOf("End of One", "It's a Start!"), rules, placed)
        assertEquals(listOf("First", "Second"), plan.map { it.entry.title })
        assertTrue(plan.all { it.because == "End of One" })
    }

    @Test fun namesMatchWhateverThePunctuation() {
        assertEquals(listOf("First"), Catchup.plan(listOf("IT’S A START"), rules, placed).map { it.entry.title })
    }

    @Test fun anotherSpellingOfTheNameCounts() {
        val censored = AchievementRule.parse("""[{"name": "T**s Up", "also": ["Tits Up"], "requirement": "", "proves": {"mission": "First"}}]""")
        assertEquals(listOf("First"), Catchup.plan(listOf("Tits Up"), censored, placed).map { it.entry.title })
        assertEquals(listOf("First"), Catchup.plan(listOf("T**s Up"), censored, placed).map { it.entry.title })
    }

    @Test fun entryAchievementsTickOnlyEntriesTheGuideHas() {
        assertEquals(listOf("Hideout one"), Catchup.plan(listOf("Clean Out", "Sharpshooter"), rules, placed).map { it.entry.title })
    }

    @Test fun nothingUnlockedPlansNothing() {
        assertTrue(Catchup.plan(emptyList(), rules, placed).isEmpty())
        assertTrue(Catchup.plan(listOf("Some other game's achievement"), rules, placed).isEmpty())
    }

    @Test fun xboxAnswersAreRead() {
        val xsts = JSONObject("""{"Token": "tok", "DisplayClaims": {"xui": [{"uhs": "hash", "xid": "123", "gtg": "Player"}]}}""")
        val session = XboxLive.session(xsts)!!
        assertEquals("XBL3.0 x=hash;tok", session.header)
        assertEquals("123", session.xuid)
        assertNull(XboxLive.session(JSONObject("""{"Token": "tok"}""")))

        val history = JSONObject("""{"titles": [{"titleId": "1", "name": "Another Game"}, {"titleId": "42", "name": "Grand Theft Auto VI"}]}""")
        assertEquals("42", XboxLive.titleId(history, "grand theft auto vi"))
        assertNull(XboxLive.titleId(history, "Not Played"))

        val page = JSONObject("""{"achievements": [{"name": "A", "progressState": "Achieved"}, {"name": "B", "progressState": "NotStarted"}], "pagingInfo": {"continuationToken": null}}""")
        assertEquals(listOf("A"), XboxLive.unlockedNames(page))
    }

    @Test fun viceCityDoesNotMatchGtaVi() {
        val viceCityOnly = JSONObject(
            """{"titles": [
                {"titleId": "10", "name": "Grand Theft Auto Vice City"},
                {"titleId": "11", "name": "Grand Theft Auto: Vice City - The Definitive Edition"}
            ]}""",
        )
        assertNull(XboxLive.titleId(viceCityOnly, XboxSync.GAME_ALIASES))

        val both = JSONObject(
            """{"titles": [
                {"titleId": "10", "name": "Grand Theft Auto Vice City"},
                {"titleId": "42", "name": "Grand Theft Auto VI™"}
            ]}""",
        )
        assertEquals("42", XboxLive.titleId(both, XboxSync.GAME_ALIASES))

        val alias = JSONObject("""{"titles": [{"titleId": "99", "name": "Grand Theft Auto: 6"}]}""")
        assertEquals("99", XboxLive.titleId(alias, XboxSync.GAME_ALIASES))

        val edition = JSONObject(
            """{"titles": [
                {"titleId": "10", "name": "Grand Theft Auto Vice City"},
                {"titleId": "77", "name": "Grand Theft Auto VI - Standard Edition"}
            ]}""",
        )
        assertEquals("77", XboxLive.titleId(edition, XboxSync.GAME_ALIASES))

        val consoleTag = JSONObject("""{"titles": [{"titleId": "88", "name": "Grand Theft Auto VI (Xbox Series X|S)"}]}""")
        assertEquals("88", XboxLive.titleId(consoleTag, XboxSync.GAME_ALIASES))
    }

    @Test fun signInRefusalsAreExplained() {
        assertTrue(XboxLive.describe("Xbox sign-in", 401, """{"XErr": 2148916233}""").contains("no Xbox profile"))
        assertTrue(XboxLive.describe("Xbox sign-in", 401, """{"XErr": 2148916238}""").contains("child account"))
    }
}
