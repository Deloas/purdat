package com.maz.rehearsal.clone;

import java.io.IOException;
import java.net.ServerSocket;

/** 让 OS 分配一个当前空闲的 TCP 端口（取号后立即释放，存在极小竞态，VS-1 可接受）。 */
public final class PortPicker {
    private PortPicker() {}

    public static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new CloneProvisioner.CloneException("PORT_PICK_FAILED", "无法分配空闲端口", e);
        }
    }
}
