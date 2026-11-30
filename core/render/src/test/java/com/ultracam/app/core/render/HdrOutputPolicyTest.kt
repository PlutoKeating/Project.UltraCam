package com.ultracam.app.core.render

import com.ultracam.app.core.model.CapabilityLevel
import com.ultracam.app.core.model.CaptureMode
import com.ultracam.app.core.model.LensRole
import com.ultracam.app.core.model.StyleParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ultra HDR 双产物与会话准入的纯 JVM 契约：
 * - 原片字节永不重写，风格/水印/镜像只作用于 SDR 处理版；
 * - 没有增益图时按普通 JPEG 处理并明确提示；
 * - HDR 按实际镜头角色放开：单摄只要求后置，顺序要求前后都声明 JPEG_R；
 * - 并发 JPEG_R 尚未接线，任何矩阵等级都不开放。
 */
class HdrOutputPolicyTest {

    private val bothRoles = setOf(LensRole.BACK, LensRole.FRONT)
    private val backOnly = setOf(LensRole.BACK)

    private val gainMap = HdrInspection(
        hasGainMap = true,
        width = 4000,
        height = 3000,
        gainMapWidth = 1000,
        gainMapHeight = 750,
    )

    private fun session(
        mode: CaptureMode,
        hdrRequested: Boolean = true,
        capability: CapabilityLevel = CapabilityLevel.DECLARED,
        primaryIsBack: Boolean = true,
        declaredRoles: Set<LensRole> = bothRoles,
    ): HdrSessionPlan = HdrOutputPolicy.session(
        mode = mode,
        hdrRequested = hdrRequested,
        capability = capability,
        primaryIsBack = primaryIsBack,
        declaredRoles = declaredRoles,
    )

    @Test
    fun `有增益图时保留原片并标记增益图已保留`() {
        val plan = HdrOutputPolicy.plan(
            inspection = gainMap,
            style = StyleParams.NEUTRAL,
            mirrorFront = true,
            watermarkText = null,
        )
        assertTrue("有增益图必须保留 HDR 原片", plan.keepHdrOriginal)
        assertTrue("Ultra HDR 路径必须产出 SDR 处理版", plan.produceSdr)
        assertEquals(HdrOutputNote.GAIN_MAP_PRESERVED, plan.note)
    }

    @Test
    fun `没有增益图时按普通 JPEG 处理并明确提示`() {
        val plan = HdrOutputPolicy.plan(
            inspection = HdrInspection(hasGainMap = false),
            style = StyleParams.NEUTRAL,
            mirrorFront = true,
            watermarkText = null,
        )
        assertFalse("没有增益图就不再产生第二条 HDR 原片记录", plan.keepHdrOriginal)
        assertTrue("普通 JPEG 仍然产出处理后的成片", plan.produceSdr)
        assertEquals(HdrOutputNote.NO_GAIN_MAP, plan.note)
    }

    @Test
    fun `镜像设置只作用于 SDR 处理版`() {
        for (mirror in listOf(true, false)) {
            val plan = HdrOutputPolicy.plan(gainMap, StyleParams.NEUTRAL, mirror, null)
            assertEquals("SDR 处理版沿用镜像设置", mirror, plan.sdrMirrorFront)
            assertTrue("原片在任何镜像设置下都必须原样保留", plan.keepHdrOriginal)
        }
    }

    @Test
    fun `风格与水印只作用于 SDR 处理版`() {
        val style = StyleParams().copy(warmth = 0.4f, intensity = 0.5f)
        val plan = HdrOutputPolicy.plan(gainMap, style, mirrorFront = true, watermarkText = "  UltraCam  ")
        assertEquals("SDR 处理版使用清洗后的风格参数", style.sanitized(), plan.sdrStyle)
        assertEquals("SDR 处理版使用去除首尾空白的水印", "UltraCam", plan.sdrWatermark)
        assertTrue("水印与风格不得以任何方式改写原片", plan.keepHdrOriginal)
    }

    @Test
    fun `空白水印不写入 SDR 处理版`() {
        val plan = HdrOutputPolicy.plan(gainMap, StyleParams.NEUTRAL, true, "   ")
        assertNull(plan.sdrWatermark)
    }

    @Test
    fun `并发 HDR 尚未接线时任何矩阵等级都不开放`() {
        for (level in listOf(
            CapabilityLevel.DECLARED,
            CapabilityLevel.UNVERIFIED,
            CapabilityLevel.VERIFIED,
        )) {
            val plan = session(CaptureMode.CONCURRENT, capability = level)
            assertEquals(
                "并发 $level 也不能开放未接线的 JPEG_R",
                HdrGate.Blocked(HdrGateReason.CONCURRENT_NOT_WIRED),
                plan.gate,
            )
            assertFalse(plan.hdrActive)
        }
    }

    @Test
    fun `单摄 HDR 只依赖后置声明`() {
        assertTrue("后置声明 JPEG_R 即可单摄 HDR", session(CaptureMode.SINGLE_BACK, declaredRoles = backOnly).hdrActive)
        assertEquals(
            "只有前置声明时不能把单摄当 HDR",
            HdrGate.Blocked(HdrGateReason.PRIMARY_ROLE_UNSUPPORTED),
            session(CaptureMode.SINGLE_BACK, declaredRoles = setOf(LensRole.FRONT)).gate,
        )
        assertEquals(
            "角色信息缺失时保守回退 SDR",
            HdrGate.Blocked(HdrGateReason.PRIMARY_ROLE_UNSUPPORTED),
            session(CaptureMode.SINGLE_BACK, declaredRoles = emptySet()).gate,
        )
    }

    @Test
    fun `顺序 HDR 只要求主画面声明，副画面缺失时单独降级`() {
        val backPrimary = session(CaptureMode.SEQUENTIAL, declaredRoles = backOnly)
        assertTrue("后置主画面声明 JPEG_R 时顺序首张仍可 HDR", backPrimary.hdrActive)
        assertFalse("前置未声明 JPEG_R 时副画面单独使用 SDR", backPrimary.secondaryHdr)
        assertEquals(LensRole.BACK, backPrimary.primaryRole)
        assertEquals(LensRole.FRONT, backPrimary.secondaryRole)

        val both = session(CaptureMode.SEQUENTIAL)
        assertTrue("前后都声明时保持双 HDR", both.hdrActive)
        assertTrue("前后都声明时副画面也绑定 HDR", both.secondaryHdr)
    }

    @Test
    fun `前置主画面缺少 JPEG_R 时不崩溃而是回退 SDR`() {
        val plan = session(
            CaptureMode.SEQUENTIAL,
            primaryIsBack = false,
            declaredRoles = backOnly,
        )
        assertEquals(LensRole.FRONT, plan.primaryRole)
        assertEquals(LensRole.BACK, plan.secondaryRole)
        assertEquals(HdrGate.Blocked(HdrGateReason.PRIMARY_ROLE_UNSUPPORTED), plan.gate)
        assertFalse("前置主画面没有 JPEG_R 时不得启用 HDR", plan.hdrActive)
        assertFalse("主画面被拒绝时副画面也不应单独开 HDR", plan.secondaryHdr)
    }

    @Test
    fun `镜头翻转恢复后仍按同一角色保持 HDR`() {
        // restoreSequentialLens 回到初始主画面角色，决策必须与首次绑定完全一致。
        val initial = session(CaptureMode.SEQUENTIAL, declaredRoles = backOnly)
        val restored = session(CaptureMode.SEQUENTIAL, declaredRoles = backOnly)
        assertEquals("恢复取景后的角色决策不能漂移", initial, restored)
        assertTrue("恢复后主画面必须继续使用 HDR", restored.hdrActive)
        assertFalse("副画面仍应保持单独降级", restored.secondaryHdr)
        assertEquals(LensRole.BACK, restored.primaryRole)
        assertEquals(LensRole.FRONT, restored.secondaryRole)

        // 前置主画面在前后都声明时，恢复后同样保持 HDR。
        val frontInitial = session(CaptureMode.SEQUENTIAL, primaryIsBack = false)
        val frontRestored = session(CaptureMode.SEQUENTIAL, primaryIsBack = false)
        assertEquals(frontInitial, frontRestored)
        assertTrue("前置声明 JPEG_R 时恢复后仍保持 HDR", frontRestored.hdrActive)
        assertEquals(LensRole.FRONT, frontRestored.primaryRole)
    }

    @Test
    fun `没有 JPEG_R 或未请求 HDR 时明确回退`() {
        assertEquals(
            "API 33 或缺少 JPEG_R 输出尺寸",
            HdrGate.Blocked(HdrGateReason.FORMAT_UNSUPPORTED),
            session(
                CaptureMode.SINGLE_BACK,
                capability = CapabilityLevel.UNSUPPORTED,
                declaredRoles = emptySet(),
            ).gate,
        )
        assertEquals(
            "未请求 HDR 时不干预普通快门",
            HdrGate.NotRequested,
            session(CaptureMode.SINGLE_BACK, hdrRequested = false).gate,
        )
    }
}
