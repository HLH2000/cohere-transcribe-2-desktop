package com.cohere.transcribe.desktop.platform

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.awt.Window

/**
 * Native OS window tweaks for the floating subtitle overlay:
 * - Windows: applies `WS_EX_TOPMOST | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW | WS_EX_LAYERED`
 *   and optional `WS_EX_TRANSPARENT` click-through lock via JNA `user32.dll`.
 * - macOS: locates `NSWindow` by title `"CohereOverlay"` via `libobjc.dylib` and sets
 *   `collectionBehavior` (`canJoinAllSpaces | fullScreenAuxiliary`) and `NSStatusWindowLevel`
 *   so subtitles float cleanly above full-screen YouTube / video players.
 */
object NativeWindowBridge {
    private const val GWL_EXSTYLE = -20
    private const val WS_EX_TOOLWINDOW = 0x00000080
    private const val WS_EX_TOPMOST = 0x00000008
    private const val WS_EX_LAYERED = 0x00080000
    private const val WS_EX_TRANSPARENT = 0x00000020
    private const val WS_EX_NOACTIVATE = 0x08000000

    private const val MAC_COLLECTION_CAN_JOIN_ALL_SPACES = 1L shl 0
    private const val MAC_COLLECTION_FULL_SCREEN_AUXILIARY = 1L shl 8
    private const val MAC_NS_STATUS_WINDOW_LEVEL = 25L

    private interface ObjCRuntime : Library {
        fun objc_getClass(name: String): Pointer?
        fun sel_registerName(name: String): Pointer?
        fun objc_msgSend(receiver: Pointer, selector: Pointer): Pointer?
        fun objc_msgSend(receiver: Pointer, selector: Pointer, arg1: Long): Pointer?
        fun objc_msgSend(receiver: Pointer, selector: Pointer, arg1: String): Pointer?
        fun objc_msgSend(receiver: Pointer, selector: Pointer, arg1: Boolean): Pointer?

        companion object {
            val INSTANCE: ObjCRuntime? by lazy {
                runCatching { Native.load("objc", ObjCRuntime::class.java) }.getOrNull()
            }
        }
    }

    private interface ObjCLongSend : Library {
        fun objc_msgSend(receiver: Pointer, selector: Pointer): Long
        fun objc_msgSend(receiver: Pointer, selector: Pointer, arg1: Long): Pointer?

        companion object {
            val INSTANCE: ObjCLongSend? by lazy {
                runCatching { Native.load("objc", ObjCLongSend::class.java) }.getOrNull()
            }
        }
    }

    private interface ObjCCStringSend : Library {
        fun objc_msgSend(receiver: Pointer, selector: Pointer): Pointer?

        companion object {
            val INSTANCE: ObjCCStringSend? by lazy {
                runCatching { Native.load("objc", ObjCCStringSend::class.java) }.getOrNull()
            }
        }
    }

    fun applyOverlayWindowStyle(window: Window, title: String, clickThrough: Boolean) {
        when (DesktopPlatform.currentOs) {
            DesktopOs.WINDOWS -> applyWindowsStyle(window, clickThrough)
            DesktopOs.MACOS -> applyMacOsStyle(title, clickThrough)
            DesktopOs.LINUX -> Unit
        }
    }

    private fun applyWindowsStyle(window: Window, clickThrough: Boolean) {
        runCatching {
            val ptr = Native.getComponentPointer(window) ?: return
            val hwnd = WinDef.HWND(ptr)
            val user32 = User32.INSTANCE
            val currentStyle = user32.GetWindowLong(hwnd, GWL_EXSTYLE)
            var nextStyle = currentStyle or WS_EX_TOPMOST or WS_EX_NOACTIVATE or WS_EX_TOOLWINDOW or WS_EX_LAYERED
            nextStyle = if (clickThrough) {
                nextStyle or WS_EX_TRANSPARENT
            } else {
                nextStyle and WS_EX_TRANSPARENT.inv()
            }
            user32.SetWindowLong(hwnd, GWL_EXSTYLE, nextStyle)
            user32.SetWindowPos(
                hwnd,
                WinDef.HWND(Pointer.createConstant(-1)), // HWND_TOPMOST
                0,
                0,
                0,
                0,
                WinUser.SWP_NOMOVE or WinUser.SWP_NOSIZE or WinUser.SWP_NOACTIVATE or WinUser.SWP_FRAMECHANGED
            )
        }
    }

    private fun applyMacOsStyle(targetTitle: String, clickThrough: Boolean) {
        runCatching {
            val objc = ObjCRuntime.INSTANCE ?: return
            val objcLong = ObjCLongSend.INSTANCE ?: return
            val nsAppClass = objc.objc_getClass("NSApplication") ?: return
            val selShared = objc.sel_registerName("sharedApplication") ?: return
            val selWindows = objc.sel_registerName("windows") ?: return
            val selCount = objc.sel_registerName("count") ?: return
            val selObjectAtIndex = objc.sel_registerName("objectAtIndex:") ?: return
            val selTitle = objc.sel_registerName("title") ?: return
            val selUtf8 = objc.sel_registerName("UTF8String") ?: return
            val selSetCollection = objc.sel_registerName("setCollectionBehavior:") ?: return
            val selSetLevel = objc.sel_registerName("setLevel:") ?: return
            val selSetIgnoresMouse = objc.sel_registerName("setIgnoresMouseEvents:") ?: return
            val selSetHidesOnDeactivate = objc.sel_registerName("setHidesOnDeactivate:") ?: return

            val sharedApp = objc.objc_msgSend(nsAppClass, selShared) ?: return
            val windows = objc.objc_msgSend(sharedApp, selWindows) ?: return
            val count = objcLong.objc_msgSend(windows, selCount)
            val behavior = MAC_COLLECTION_CAN_JOIN_ALL_SPACES or MAC_COLLECTION_FULL_SCREEN_AUXILIARY

            for (i in 0L until count) {
                val win = objc.objc_msgSend(windows, selObjectAtIndex, i) ?: continue
                val titleObj = objc.objc_msgSend(win, selTitle) ?: continue
                val utf8Ptr = objc.objc_msgSend(titleObj, selUtf8) ?: continue
                val winTitle = utf8Ptr.getString(0, "UTF-8")
                if (winTitle == targetTitle) {
                    objcLong.objc_msgSend(win, selSetCollection, behavior)
                    objcLong.objc_msgSend(win, selSetLevel, MAC_NS_STATUS_WINDOW_LEVEL)
                    objc.objc_msgSend(win, selSetHidesOnDeactivate, false)
                    objc.objc_msgSend(win, selSetIgnoresMouse, clickThrough)
                }
            }
        }
    }
}
