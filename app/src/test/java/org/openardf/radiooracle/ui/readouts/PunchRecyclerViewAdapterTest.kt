package org.openardf.radiooracle.ui.readouts

import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.room.ARDFRepository
import org.openardf.radiooracle.backend.room.entity.embeddeds.AliasPunch
import org.openardf.radiooracle.shared.domain.RaceType
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PunchRecyclerViewAdapterTest {
    @After
    fun releaseDatabase() {
        DataProcessor.resetForTests()
        ARDFRepository.resetForTests()
    }

    @Test
    fun recycledRowsShowTheCourseVisitOrTheRadioPunchPosition() {
        val context = RuntimeEnvironment.getApplication()
        ARDFRepository.initialize(context)
        DataProcessor.initialize(context)
        val parent = FrameLayout(context)
        val punches = listOf(AliasPunch(), AliasPunch())
        val visits = listOf(12, null)
        val orienteering = PunchRecyclerViewAdapter(punches, context, RaceType.ORIENTEERING, visits)
        val holder = orienteering.onCreateViewHolder(parent, 0)
        orienteering.onBindViewHolder(holder, 0)
        assertEquals("12", holder.punchOrder.text.toString())
        orienteering.onBindViewHolder(holder, 1)
        assertEquals("", holder.punchOrder.text.toString())

        val foxoring = PunchRecyclerViewAdapter(punches, context, RaceType.FOXORING, visits)
        foxoring.onBindViewHolder(holder, 1)
        assertEquals("1", holder.punchOrder.text.toString())
    }
}
