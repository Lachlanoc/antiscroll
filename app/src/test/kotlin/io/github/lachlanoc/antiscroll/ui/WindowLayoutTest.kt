package io.github.lachlanoc.antiscroll.ui

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WindowLayoutTest {
    @Test
    fun `upright phones have a bottom bar and one pane`() {
        for ((width, height) in listOf(320 to 568, 360 to 640, 384 to 832, 411 to 891)) {
            assertThat(windowLayout(width.dp, height.dp)).isEqualTo(WindowLayout(useRail = false))
        }
    }

    @Test
    fun `a phone in landscape has a rail, small bars, and two panes only if they fit`() {
        val large = windowLayout(832.dp, 384.dp)
        assertThat(large.useRail).isTrue()
        assertThat(large.isShort).isTrue()
        assertThat(large.hasTwoPanes).isTrue()

        val small = windowLayout(568.dp, 320.dp)
        assertThat(small.useRail).isTrue()
        assertThat(small.hasTwoPanes).isFalse()
    }

    @Test
    fun `unfolded phones and tablets have two panes`() {
        for ((width, height) in listOf(673 to 841, 800 to 1280, 1280 to 800)) {
            val layout = windowLayout(width.dp, height.dp)
            assertThat(layout.useRail).isTrue()
            assertThat(layout.hasTwoPanes).isTrue()
            assertThat(layout.isShort).isFalse()
        }
        assertThat(windowLayout(1280.dp, 800.dp).listPaneWidth).isEqualTo(360.dp)
    }

    @Test
    fun `large text needs wider panes`() {
        assertThat(windowLayout(673.dp, 841.dp, fontScale = 1.5f).hasTwoPanes).isFalse()
        assertThat(windowLayout(1280.dp, 800.dp, fontScale = 2f).hasTwoPanes).isTrue()
    }

    @Test
    fun `panes meet at the hinge`() {
        val layout = windowLayout(1114.dp, 720.dp, hinge = Hinge(540.dp, 574.dp))
        assertThat(layout.listPaneWidth).isEqualTo(460.dp)
        assertThat(layout.paneGap).isEqualTo(34.dp)
    }

    @Test
    fun `a hinge that leaves no room for a list is ignored`() {
        assertThat(windowLayout(1000.dp, 700.dp, hinge = Hinge(200.dp, 210.dp)))
            .isEqualTo(windowLayout(1000.dp, 700.dp))
    }

    @Test
    fun `a small multi-window is treated like a phone`() {
        assertThat(windowLayout(300.dp, 400.dp)).isEqualTo(WindowLayout(useRail = false))
    }
}
