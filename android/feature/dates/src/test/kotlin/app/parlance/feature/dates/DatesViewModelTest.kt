package app.parlance.feature.dates

import app.parlance.core.dates.Check
import app.parlance.core.dates.Cost
import app.parlance.core.dates.DateIdeas
import app.parlance.core.dates.Diet
import app.parlance.core.dates.Energy
import app.parlance.core.dates.Interest
import app.parlance.core.dates.Preferences
import app.parlance.core.dates.Setting
import app.parlance.core.dates.Stage
import app.parlance.core.dates.Weather
import app.parlance.core.dates.dateCatalog
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA. Everyone is invented. Exercises the real ranking and scoped X Vault operations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DatesViewModelTest {
    private lateinit var world: DatesTestWorld

    @Before
    fun setUp() {
        world = DatesTestWorld()
    }

    @After
    fun close() = world.close()

    @Test
    fun sameNameDoesNotShareInterestsListsPlansOrWrites() {
        val first = world.person("Orla Testwell", "Concerts")
        val second = world.person("Orla Testwell", "Chess")
        runBlocking {
            world.vault.withConnection(first) {
                val imported = it.facts.add(FactCategory.ACTIVITY, "Hiking", Provenance.IMPORTED)
                it.facts.confirm(imported.id)
            }
        }
        val model = world.start()
        val people = model.people!!
        assertNotEquals(people[0].number, people[1].number)
        model.choose(people.single { it.id == first })
        settle { !model.loading }
        assertEquals(setOf(Interest.MUSIC, Interest.OUTDOORS), model.choices.shared)
        assertEquals(Provenance.IMPORTED, model.sources.single { it.tag == Interest.OUTDOORS }.provenance)
        val idea = model.ideas.first().idea
        model.mark(idea, Mark.SAVED)
        settle { !model.marking }
        assertEquals(Mark.SAVED, model.marks!!.byTitle[idea.title])
        assertTrue(world.facts(first).none { it.category == FactCategory.DATE_IDEA })
        model.openPlan(idea)
        model.tick(Check.TELL_A_FRIEND)
        model.choose(people.single { it.id == second })
        assertNull(model.plan)
        assertTrue(model.sources.isEmpty())
        assertTrue(model.checked.isEmpty())
        settle { !model.loading }
        assertEquals(Marks(), model.marks)
        assertEquals(setOf(Interest.GAMES), model.choices.shared)
        val other = model.ideas.first().idea
        model.openPlan(other)
        model.saveToPerson(first)
        assertEquals(DetailState.READY, model.detail)
        model.saveToPerson(second)
        model.saveToPerson(second)
        settle { model.detail != DetailState.SAVING }
        assertEquals(DetailState.SAVED, model.detail)
        model.back()
        model.openPlan(other)
        model.saveToPerson(second)
        settle { model.detail != DetailState.SAVING }
        assertTrue(world.facts(first).none { it.category == FactCategory.DATE_IDEA })
        val saved = world.facts(second).single { it.category == FactCategory.DATE_IDEA }
        assertTrue(saved.confirmed)
        assertEquals(Provenance.USER_ENTERED, saved.provenance)
        assertEquals(other.title, saved.text)
        model.choose(null)
        settle { !model.loading }
        assertTrue(model.choices.shared.isEmpty())
    }

    @Test
    fun switchingPeopleDropsALateVaultRead() {
        val first = world.person("Orla Testwell", "Live music")
        val second = world.person("Orlie Testwell", "Art")
        val waiting = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val delayed = object : ConnectionVault by world.vault {
            override suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T {
                val value = world.vault.withConnection(id, block)
                if (id == first) {
                    entered.complete(Unit)
                    waiting.await()
                }
                return value
            }
        }
        val model = world.start(delayed)
        model.choose(model.people!!.single { it.id == first })
        settle { entered.isCompleted }
        model.choose(model.people!!.single { it.id == second })
        waiting.complete(Unit)
        settle { !model.loading }
        assertEquals(second, model.person!!.id)
        assertEquals(setOf(Interest.ART), model.choices.shared)
    }

    @Test
    fun refreshNeverRepeatsUntilRestartAndRespectsActionsAndFilters() {
        val model = world.start()
        assertEquals(DateIdeas.top(Preferences(), 3), model.ideas)
        val first = model.ideas.first().idea
        model.mark(first, Mark.DISMISSED)
        settle { !model.marking }
        val second = model.ideas.first().idea
        model.mark(second, Mark.DONE)
        settle { !model.marking }
        val seen = mutableSetOf(first, second)
        while (true) {
            for (match in model.ideas) assertTrue(seen.add(match.idea))
            if (!model.more) break
            model.refresh()
        }
        assertTrue(seen.size > 8)
        model.refresh()
        assertFalse(model.refreshed)
        assertTrue(model.ideas.none { it.idea == first || it.idea == second })
        val reopened = world.start()
        assertEquals(model.ideas, reopened.ideas)
        reopened.mark(first, null)
        settle { !reopened.marking }
        assertEquals(first, reopened.ideas.first().idea)
        reopened.change(Preferences(settings = setOf(Setting.OUTDOOR), weather = Weather.RAIN))
        assertTrue(reopened.ideas.isEmpty())
        reopened.change(Preferences(
            stage = Stage.EARLY, maxCost = Cost.FREE, energies = setOf(Energy.CALM),
            maxMinutes = 60, diets = setOf(Diet.HALAL), weather = Weather.RAIN,
        ))
        assertTrue(reopened.ideas.isNotEmpty())
        assertTrue(reopened.ideas.all { it.idea.cost == Cost.FREE && it.idea.setting != Setting.OUTDOOR && it.idea.minutes <= 60 })
    }

    @Test
    fun aSavedPrivatePlanCannotBypassFirstDateSafety() {
        val model = world.start()
        val home = dateCatalog.first { it.privateSetting }
        model.change(Preferences(stage = Stage.ESTABLISHED))
        model.mark(home, Mark.SAVED)
        settle { !model.marking }
        model.openPlan(home)
        assertTrue(Check.CHECK_SHARED_PREFERENCES in model.plan!!.checklist)
        model.back()
        model.change(Preferences(stage = Stage.FIRST_DATE))
        model.showIdeas(Mark.SAVED)
        model.openPlan(home)
        assertNull(model.plan)
        model.openPlan(model.ideas.first().idea)
        assertTrue(model.plan!!.checklist.containsAll(listOf(
            Check.MEET_IN_PUBLIC, Check.TELL_A_FRIEND, Check.OWN_WAY_HOME, Check.WATCH_YOUR_DRINK, Check.CHECK_OPENING_HOURS,
        )))
    }

    @Test
    fun missingPersonNeverRedirectsAndLockedVaultStillAllowsBrowsing() {
        val id = world.person("Orla Testwell", "Concerts")
        val model = world.start()
        model.choose(model.people!!.single())
        settle { !model.loading }
        model.openPlan(model.ideas.first().idea)
        runBlocking { world.vault.deleteConnection(id) }
        model.saveToPerson(id)
        settle { model.detail != DetailState.SAVING }
        assertEquals(DetailState.FAILED, model.detail)
        model.choose(model.people!!.single())
        settle { !model.loading }
        assertTrue(model.profileFailed)
        assertTrue(model.sources.isEmpty())
        assertNull(model.marks)
        val locked = world.start(object : ConnectionVault by world.vault {
            override suspend fun connections(): Nothing = throw UnsatisfiedLinkError()
        })
        assertTrue(locked.peopleFailed)
        assertTrue(locked.ideas.isNotEmpty())
    }
}
