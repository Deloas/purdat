package com.maz.rehearsal.cleanup;

/**
 * run 在「当前 JVM」内是否仍处于非终态运行中。
 *
 * <p>这是孤儿判定的存活权威：硬崩溃后的旧进程不会在本进程注册表留下任何活动 run，
 * 其残留资源因此可被回收；本进程内正在跑的 run（含 repeat 子轮）受此保护，
 * 即使资源年龄超过阈值也不删。
 */
@FunctionalInterface
public interface RunLiveness {

    boolean isRunActive(String runCode);
}
