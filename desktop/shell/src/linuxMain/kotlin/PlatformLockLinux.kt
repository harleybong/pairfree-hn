@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.omegadestroyer.pairfree.shell

import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.posix.PTHREAD_MUTEX_RECURSIVE
import platform.posix.pthread_mutexattr_destroy
import platform.posix.pthread_mutexattr_init
import platform.posix.pthread_mutexattr_settype
import platform.posix.pthread_mutexattr_t
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock

/** A recursive pthread mutex, as [PlatformLock] promises. */
actual class PlatformLock {
    private val mutex = nativeHeap.alloc<pthread_mutex_t>().also { target ->
        val attributes = nativeHeap.alloc<pthread_mutexattr_t>()
        pthread_mutexattr_init(attributes.ptr)
        pthread_mutexattr_settype(attributes.ptr, PTHREAD_MUTEX_RECURSIVE.toInt())
        pthread_mutex_init(target.ptr, attributes.ptr)
        pthread_mutexattr_destroy(attributes.ptr)
        nativeHeap.free(attributes.rawPtr)
    }

    actual fun lock() {
        pthread_mutex_lock(mutex.ptr)
    }

    actual fun unlock() {
        pthread_mutex_unlock(mutex.ptr)
    }
}
