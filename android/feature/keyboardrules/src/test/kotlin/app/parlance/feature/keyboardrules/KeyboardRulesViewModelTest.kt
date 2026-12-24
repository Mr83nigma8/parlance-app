package app.parlance.feature.keyboardrules

import app.parlance.core.keyboardprefs.AppKeyboardMode
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.KeyboardPolicyRules
import app.parlance.core.keyboardprefs.SensitiveAppCategory
import app.parlance.feature.keyboardrules.di.KeyboardRulesClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure JVM tests for [KeyboardRulesViewModel]. TEST DATA throughout. */
@OptIn(ExperimentalCoroutinesApi::class)
class KeyboardRulesViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = object : KeyboardRulesClock {
        override fun nowEpochMillis(): Long = 1_766_534_400_000L
    }

    private val sampleApps = listOf(
        InstalledAppInfo("com.example.chatapp", "Chatbox (TEST DATA)"),
        InstalledAppInfo("com.example.bank.mobile", "Harbor Bank (TEST DATA)"),
        InstalledAppInfo("com.example.passvault", "KeyKeep Password Manager (TEST DATA)"),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeStore(
        var rules: KeyboardPolicyRules? = KeyboardPolicyRules.EMPTY,
        var throwLinkageOnLoad: Boolean = false,
        var throwLinkageOnSave: Boolean = false,
    ) : KeyboardRulesStore {
        var saveCalls = 0
        var deleteCalls = 0

        override suspend fun load(): KeyboardPolicyRules? {
            if (throwLinkageOnLoad) throw UnsatisfiedLinkError("native error")
            return rules
        }

        override suspend fun save(rules: KeyboardPolicyRules): Boolean {
            saveCalls++
            if (throwLinkageOnSave) throw UnsatisfiedLinkError("native error")
            this.rules = rules
            return true
        }

        override suspend fun deleteAll(): Boolean {
            deleteCalls++
            rules = KeyboardPolicyRules.EMPTY
            return true
        }
    }

    private fun fakeLister(apps: List<InstalledAppInfo> = sampleApps) = object : InstalledAppLister {
        override suspend fun listLauncherApps(): List<InstalledAppInfo> = apps
    }

    @Test
    fun searchModesPauseAndResetAllWorkCleanly() {
        val store = FakeStore()
        val vm = KeyboardRulesViewModel(KeyboardRulesRepository(store), fakeLister(), clock)

        assertTrue(vm.loaded)
        assertEquals(3, vm.apps.size)

        // Banking app is blocked by default
        assertEquals(
            KeyboardDecision.BlockedDefaultSensitiveApp(SensitiveAppCategory.BANKING_AND_FINANCE),
            vm.decisionFor("com.example.bank.mobile"),
        )

        // Search narrows list
        vm.onSearchQueryChange("harbor")
        assertEquals(listOf("com.example.bank.mobile"), vm.filteredApps.map { it.packageName })
        vm.onSearchQueryChange("")

        // Block, pause, and visit-only
        vm.setAppMode("com.example.chatapp", AppKeyboardMode.Blocked)
        assertEquals(KeyboardDecision.BlockedForApp, vm.decisionFor("com.example.chatapp"))

        vm.pauseApp("com.example.chatapp", PauseDurationOption.ONE_HOUR)
        assertTrue(vm.decisionFor("com.example.chatapp") is KeyboardDecision.PausedForApp)

        vm.setAppMode("com.example.chatapp", AppKeyboardMode.VisitOnly)
        assertEquals(KeyboardDecision.AllowInsert(visitOnly = true), vm.decisionFor("com.example.chatapp"))

        // Reset all requires confirmation
        vm.requestResetAll()
        assertTrue(vm.confirmReset)
        vm.dismissResetAll()
        assertEquals(1, vm.rules.size)

        vm.requestResetAll()
        vm.confirmResetAll()
        assertTrue(vm.rules.isEmpty)
        assertEquals(1, store.deleteCalls)
    }

    @Test
    fun linkageErrorAndToStringRedactionStaySafe() {
        val loadFail = FakeStore(throwLinkageOnLoad = true)
        val vm1 = KeyboardRulesViewModel(KeyboardRulesRepository(loadFail), fakeLister(), clock)
        assertTrue(vm1.storageUnreadable)

        val saveFail = FakeStore(throwLinkageOnSave = true)
        val vm2 = KeyboardRulesViewModel(KeyboardRulesRepository(saveFail), fakeLister(), clock)
        vm2.setAppMode("com.example.chatapp", AppKeyboardMode.Blocked)
        assertEquals(KeyboardRulesNotice.SAVE_FAILED, vm2.notice)

        assertFalse(vm2.toString().contains("com.example.chatapp"))
        assertFalse(sampleApps.first().toString().contains("Chatbox"))
        assertFalse(sampleApps.first().toString().contains("com.example.chatapp"))
    }
}
