package io.github.omegadestroyer.pairfree.shell

import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

actual fun runThreads(count: Int, block: (Int) -> Unit) {
    val workers = (0 until count).map { Worker.start() }
    try {
        val futures = workers.mapIndexed { n, worker ->
            worker.execute(TransferMode.SAFE, { n to block }) { (index, work) -> work(index) }
        }
        futures.forEach { it.result }
    } finally {
        workers.forEach { it.requestTermination().result }
    }
}
