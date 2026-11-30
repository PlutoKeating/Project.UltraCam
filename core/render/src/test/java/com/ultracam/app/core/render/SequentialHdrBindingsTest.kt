package com.ultracam.app.core.render

import com.ultracam.app.core.model.LensRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 顺序拍摄每一路 HDR 绑定的状态回归。
 *
 * 这不是重复调用纯策略：它模拟 CaptureViewModel 的真实调用序列
 * （打开主画面 → 翻转副画面 → 恢复主画面），并覆盖单路降级后另一路不受影响。
 */
class SequentialHdrBindingsTest {

    @Test
    fun `后置单 HDR 时主画面绑 HDR，副画面绑 SDR`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = false,
        )
        assertTrue("主画面必须继续绑 JPEG_R", bindings.hdrFor(LensRole.BACK))
        assertFalse("副画面未声明 JPEG_R 时必须绑普通 JPEG", bindings.hdrFor(LensRole.FRONT))
    }

    @Test
    fun `完整顺序拍摄与恢复取景保持每路格式`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = false,
        )

        // 首次打开主画面、翻转后的副画面、拍完恢复主画面。
        val binds = listOf(
            bindings.hdrFor(LensRole.BACK),
            bindings.hdrFor(LensRole.FRONT),
            bindings.hdrFor(LensRole.BACK),
        )
        assertEquals(
            "主画面两次绑定都必须是 HDR，副画面一次必须是 SDR",
            listOf(true, false, true),
            binds,
        )
    }

    @Test
    fun `双 HDR 时两路都绑定 HDR`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = true,
        )
        assertTrue(bindings.hdrFor(LensRole.BACK))
        assertTrue(bindings.hdrFor(LensRole.FRONT))
        assertEquals(listOf(true, true, true), listOf(
            bindings.hdrFor(LensRole.BACK),
            bindings.hdrFor(LensRole.FRONT),
            bindings.hdrFor(LensRole.BACK),
        ))
    }

    @Test
    fun `副画面拒绝 JPEG_R 只降级副画面`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = true,
        )

        assertTrue("类型声明支持但相机拒绝时必须记录降级", bindings.onFormatRejected(LensRole.FRONT))
        assertTrue("副画面失败不能拖累主画面", bindings.hdrFor(LensRole.BACK))
        assertFalse("副画面自身降为 SDR", bindings.hdrFor(LensRole.FRONT))
        assertFalse("重复拒绝不得重复降级", bindings.onFormatRejected(LensRole.FRONT))
    }

    @Test
    fun `主画面拒绝 JPEG_R 只降级主画面`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = true,
        )

        assertTrue(bindings.onFormatRejected(LensRole.BACK))
        assertFalse(bindings.hdrFor(LensRole.BACK))
        assertTrue("主画面失败不影响已声明的副画面", bindings.hdrFor(LensRole.FRONT))
    }

    @Test
    fun `前置主画面时角色顺序同样成立`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.FRONT,
            secondaryRole = LensRole.BACK,
            primaryHdr = true,
            secondaryHdr = false,
        )
        assertEquals(listOf(true, false, true), listOf(
            bindings.hdrFor(LensRole.FRONT),
            bindings.hdrFor(LensRole.BACK),
            bindings.hdrFor(LensRole.FRONT),
        ))
    }

    @Test
    fun `全部禁用后恢复取景也不能重新打开 HDR`() {
        val bindings = SequentialHdrBindings(
            primaryRole = LensRole.BACK,
            secondaryRole = LensRole.FRONT,
            primaryHdr = true,
            secondaryHdr = true,
        )
        bindings.disableAll()
        assertFalse(bindings.hdrFor(LensRole.BACK))
        assertFalse(bindings.hdrFor(LensRole.FRONT))
    }
}
