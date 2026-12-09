package com.engcamera.util

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/**
 * 「本次启动只提示一次」的会话标记（v0.6.62，用户需求 2026-12-09）。
 *
 * 用户要求（两条）：
 * - 图片水印右下角拉杆的引导气泡：「每次启动 app 只显示 3 秒，3 秒后本次启动就不再提示」
 * - 拍照标注页编辑按钮的引导气泡：「也改成每次启动 app 只提示一次，不要每次拍照都弹」
 *
 * 所以提示的显示条件是**两级**：
 * 1. 用户没点过「不再提示」（持久化，见 `WatermarkRepository.xxxHintDismissed`）；
 * 2. **本次启动还没提示过**（本对象，纯内存）。
 *
 * ⚠ 必须是内存态、不能落盘：进程被杀后重新启动就重新提示一次，这正是用户要的
 * 「下次启动 app 就再只展示 3 秒」。放在 object 里天然满足（Application 进程存活期内唯一）。
 *
 * 用 [MutableState] 而不是普通 Boolean：Compose 里读它会自动订阅重组，
 * 不需要调用方再包一层 `remember { mutableStateOf(...) }`。
 */
object HintSession {

    /** 图片水印拉杆的引导气泡：本次启动是否已展示过 */
    val imageHandleShown: MutableState<Boolean> = mutableStateOf(false)

    /** 拍照标注页「编辑水印」按钮的引导气泡：本次启动是否已展示过 */
    val editButtonShown: MutableState<Boolean> = mutableStateOf(false)
}
