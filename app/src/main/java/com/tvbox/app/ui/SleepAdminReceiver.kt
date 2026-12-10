package com.tvbox.app.ui

import android.app.admin.DeviceAdminReceiver

/**
 * 定时关闭熄屏用的设备管理员：仅申请 force-lock（锁屏/熄屏）能力，
 * 不做任何策略下发；用户可在系统设置-安全-设备管理员中随时取消。
 */
class SleepAdminReceiver : DeviceAdminReceiver()
