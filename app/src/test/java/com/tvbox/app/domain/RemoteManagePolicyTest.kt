package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** 远程管理始终监听内网的纯领域回归。 */
class RemoteManagePolicyTest {

    @Test
    fun alwaysBindsLanAndDisplaysDetectedAddress() {
        assertEquals("0.0.0.0", RemoteManagePolicy.bindHost())
        assertEquals("192.168.1.23", RemoteManagePolicy.displayHost("192.168.1.23"))
        assertEquals("127.0.0.1", RemoteManagePolicy.displayHost(""))
    }
}
