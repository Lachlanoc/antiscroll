package io.github.lachlanoc.antiscroll.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class AccessibilityServiceConfigTest {
    @Test
    fun `initial scope is exactly our own package`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.resources.getXml(R.xml.accessibility_service_config).use { parser ->
            while (parser.next() != XmlPullParser.START_TAG) Unit

            val packageNames = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "packageNames")

            assertThat(packageNames).isEqualTo("io.github.lachlanoc.antiscroll")
        }
    }
}
