@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.windows.CRITICAL_SECTION
import platform.windows.EnterCriticalSection
import platform.windows.InitializeCriticalSection
import platform.windows.LeaveCriticalSection

/** A Windows critical section: reentrant for the thread that holds it, as [PlatformLock] promises. */
actual class PlatformLock {
    private val section = nativeHeap.alloc<CRITICAL_SECTION>().also { InitializeCriticalSection(it.ptr) }

    actual fun lock() = EnterCriticalSection(section.ptr)

    actual fun unlock() = LeaveCriticalSection(section.ptr)
}
