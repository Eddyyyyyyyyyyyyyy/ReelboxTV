package com.reelix.app.ui.screen.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class CastRoleFormatTest {

    @Test
    fun `正常角色名在前面加上紧凑中点饰前缀`() {
        assertEquals("饰·李逍遥", formatCastCreditRole("李逍遥", "胡歌"))
        assertEquals("饰·赵灵儿", formatCastCreditRole("饰 赵灵儿", "刘亦菲"))
        assertEquals("饰·景天", formatCastCreditRole("饰·景天", "胡歌"))
    }

    @Test
    fun `导演等职业标签保持原样不加饰前缀`() {
        assertEquals("导演", formatCastCreditRole("导演", "李国立"))
        assertEquals("编剧", formatCastCreditRole("编剧", "张三"))
        assertEquals("演员", formatCastCreditRole("演员", "李四"))
    }

    @Test
    fun `空角色或自指角色统一回退为演员`() {
        assertEquals("演员", formatCastCreditRole(null, "胡歌"))
        assertEquals("演员", formatCastCreditRole("", "胡歌"))
        assertEquals("演员", formatCastCreditRole("胡歌", "胡歌"))
        assertEquals("演员", formatCastCreditRole("自己", "胡歌"))
    }
}
