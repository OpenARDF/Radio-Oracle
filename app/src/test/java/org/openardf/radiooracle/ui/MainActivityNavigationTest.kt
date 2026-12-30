package org.openardf.radiooracle.ui

import android.os.Bundle
import android.os.Looper
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.NavHostFragment
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.room.entity.Competitor
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.ui.competitors.CompetitorFragment
import org.openardf.radiooracle.ui.competitors.CompetitorTableDisplayType
import org.openardf.radiooracle.ui.readouts.ReadoutFragment
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityNavigationTest {
    @Test
    fun `cold start attaches the navigation controller`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            assertNotNull(controller.get().navHost().navController.currentDestination)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `closing and reopening Readouts cancels the old refresh and starts a new one`() = runBlocking {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val navHost = activity.navHost()
        val looper = shadowOf(Looper.getMainLooper())
        val race = Race().copy(name = "Readout lifecycle")
        val model = ViewModelProvider(activity)[SelectedRaceViewModel::class.java]
        try {
            DataProcessor.get().createRace(race)
            model.setRace(race.id)
            awaitUi { model.getCurrentRace()?.id == race.id }
            navHost.navController.navigate(R.id.openRace)
            navHost.navController.navigate(R.id.navigation_readouts)
            navHost.childFragmentManager.executePendingTransactions()
            val first = navHost.readoutCounter()
            awaitUi { first.text.toString() == "0/0" }

            navHost.navController.popBackStack()
            navHost.childFragmentManager.executePendingTransactions()
            // Cross the three-second refresh interval with the original fragment detached.
            first.text = "detached"
            looper.idleFor(Duration.ofSeconds(4))
            navHost.navController.navigate(R.id.navigation_readouts)
            navHost.childFragmentManager.executePendingTransactions()
            val second = navHost.readoutCounter()
            awaitUi { second.text.toString() == "0/0" }
            assertEquals("detached", first.text.toString())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `restoring Competitors in a fresh process reopens its selected race`() = runBlocking {
        val saved = Bundle()
        val original = Robolectric.buildActivity(MainActivity::class.java).setup()
        val race = Race().copy(name = "Restored race")
        DataProcessor.get().createRace(race)
        val model = ViewModelProvider(original.get())[SelectedRaceViewModel::class.java]
        model.setRace(race.id)
        awaitUi { model.getCurrentRace()?.id == race.id }
        val navHost = original.get().navHost()
        navHost.navController.navigate(R.id.openRace)
        navHost.navController.navigate(R.id.navigation_competitors)
        navHost.childFragmentManager.executePendingTransactions()
        original.pause().saveInstanceState(saved).stop().destroy()

        // Persist fragment state but discard the processor, as Android does on process death.
        DataProcessor.resetForTests()
        val restored = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        try {
            val restoredHost = restored.get().navHost()
            assertEquals(R.id.navigation_competitors, restoredHost.navController.currentDestination?.id)
            assertEquals(
                CompetitorFragment::class.java,
                restoredHost.childFragmentManager.primaryNavigationFragment?.javaClass
            )
            val restoredModel = ViewModelProvider(restored.get())[SelectedRaceViewModel::class.java]
            awaitUi { restoredModel.getCurrentRace()?.id == race.id }
            // The count belongs to the selected race and must remain above the scrolling rows.
            val root = restoredHost.childFragmentManager.primaryNavigationFragment!!.requireView()
            val labels = arrayListOf<android.view.View>()
            root.findViewsWithText(labels, "Competitors (0)", android.view.View.FIND_VIEWS_WITH_TEXT)
            assertEquals(1, labels.size)
            val heading = labels.single() as TextView
            DataProcessor.get().createOrUpdateCompetitor(Competitor(java.util.UUID.randomUUID(), race.id,
                firstName = "Birch", lastName = "Owl", club = "", index = "", startNumber = 1))
            awaitUi { heading.text.toString() == "Competitors (1)" }
            val picker = root.findViewById<android.widget.AutoCompleteTextView>(R.id.competitor_fragment_display_type)
            fun select(type: CompetitorTableDisplayType) {
                picker.onItemClickListener!!.onItemClick(android.widget.ListView(root.context), picker,
                    type.value, type.value.toLong())
            }
            select(CompetitorTableDisplayType.FINISH_REACHED)
            DataProcessor.get().createOrUpdateCompetitor(Competitor(java.util.UUID.randomUUID(), race.id,
                firstName = "Aster", lastName = "Owl", club = "", index = "", startNumber = 2))
            awaitUi { heading.text.toString() == "Showing 0 of 2 competitors" }
            select(CompetitorTableDisplayType.OVERVIEW)
            awaitUi { heading.text.toString() == "Competitors (2)" }
        } finally {
            restored.pause().stop().destroy()
        }
    }

    private fun MainActivity.navHost() =
        supportFragmentManager.findFragmentById(R.id.nav_host_fragment_activity_main) as NavHostFragment

    private fun NavHostFragment.readoutCounter(): TextView =
        (childFragmentManager.primaryNavigationFragment as ReadoutFragment).requireView()
            .findViewById(R.id.readouts_started_text)

    private suspend fun awaitUi(predicate: () -> Boolean) = withTimeout(10_000) {
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) break
            delay(10)
        }
    }
}
