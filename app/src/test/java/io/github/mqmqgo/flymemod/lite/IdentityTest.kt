package io.github.mqmqgo.flymemod.lite

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], application = Application::class, manifest = Config.NONE)
class IdentityTest {
    @Test fun legacySettingsRoundTripWithNewIdentity() {
        val app = RuntimeEnvironment.getApplication()
        val source = """{"format":"dev.rikumi.flymemod.settings","version":1,"settings":{
            "notification_stack":{"type":"boolean","value":true},
            "notification_contour_style":{"type":"int","value":1},
            "foreign_setting":{"type":"boolean","value":true}}}"""
        val decoded = SettingsBackup.decode(source.byteInputStream())
        assertEquals(mapOf<String, Any>(ModuleSettings.NOTIFICATION_STACK to true,
            ModuleSettings.NOTIFICATION_CONTOUR_STYLE to 1), decoded)
        SettingsBackup.restore(app, decoded)
        val exported = SettingsBackup.encode(app)
        assertEquals(BuildConfig.APPLICATION_ID + ".settings", JSONObject(exported).getString("format"))
        val roundTrip = SettingsBackup.decode(exported.byteInputStream())
        decoded.forEach { (key, value) -> assertEquals(value, roundTrip[key]) }
    }

    @Test fun rejectWrongFormatVersionAndValueType() {
        val base = """{"format":"dev.rikumi.flymemod.settings","version":1,"settings":{
            "notification_stack":{"type":"boolean","value":true}}}"""
        listOf(base.replace("dev.rikumi", "unrelated"), base.replace(":1,", ":2,"),
            base.replace("boolean", "int").replace("true", "1")).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                SettingsBackup.decode(invalid.byteInputStream())
            }
        }
    }

    @Test fun moduleResourcesAndIpcUseNewPackage() {
        val id = "io.github.mqmqgo.flymemod.lite"
        assertEquals(id, BuildConfig.APPLICATION_ID)
        assertEquals("$id.settings", ModuleSettings.URI.authority)
        assertEquals("$id.icons", SystemIconPackStore.URI.authority)
        assertEquals("$id.permission.CHECK_HEADS_UP", HeadsUpCheck.PERMISSION)
        assertEquals("$id.action.CHECK_HEADS_UP", HeadsUpCheck.ACTION)
        assertEquals("custom($id/.DndTileService)", DndTileService.SPEC)
        assertEquals("custom($id/$id.DndTileService)", DndTileService.FULL_SPEC)
        assertEquals(HomeControlsTileService::class.java.name, HomeControlsTileSettings.SERVICE)
        assertTrue(HookSafety.isProtected(id))
    }
}
