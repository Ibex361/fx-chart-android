package io.github.ibex361.zigzag

/** JNI entry to the embedded Node runtime (see cpp/native-lib.cpp). Call [start] once per process. */
class NodeBridge {
    /** Blocks until Node exits. [envPairs] are "KEY=value" strings set before Node boots. */
    external fun start(args: Array<String>, envPairs: Array<String>, workDir: String): Int

    companion object {
        init {
            System.loadLibrary("native-lib")
            System.loadLibrary("node")
        }
    }
}
