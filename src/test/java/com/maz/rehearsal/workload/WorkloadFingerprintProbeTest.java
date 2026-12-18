package com.maz.rehearsal.workload;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VS-8：磁盘指纹稳定性回归。
 * 真跑 RH-20261218-0019 repeat=3 时，三轮唯一跨轮差异是 df 行的实时
 * Used/Available 块计数，导致整组被误判 INCOMPARABLE。指纹必须剔除这类监控波动，
 * 但保留设备/文件系统/挂载点/ROTA 等稳定身份。
 */
class WorkloadFingerprintProbeTest {

    private static final String ROTA_AND_LSBLK =
            "---ROTA---\n"
                    + "/sys/block/sde/queue/rotational=1\n"
                    + "---LSBLK---\n"
                    + "NAME ROTA TYPE\n"
                    + "sde     1 disk";

    private String facts(long used, long avail, String usePct) {
        return "/dev/sde ext4 1055762868 " + used + " " + avail + " " + usePct + " /var/lib/mysql\n"
                + ROTA_AND_LSBLK;
    }

    @Test
    void volatileDfCountersAreStrippedButIdentityRemains() {
        String stabilized = WorkloadFingerprintProbe.stabilizeDiskFacts(
                facts(36314952L, 965744444L, "4%"));

        assertTrue(stabilized.contains("/dev/sde ext4 /var/lib/mysql"),
                "必须保留设备/文件系统/挂载点: " + stabilized);
        assertTrue(stabilized.contains("/sys/block/sde/queue/rotational=1"));
        assertTrue(stabilized.contains("sde     1 disk") || stabilized.contains("sde 1 disk")
                || stabilized.contains("sde     1 disk"));
        assertFalse(stabilized.contains("36314952"), "已用块计数是易变监控量，必须剔除");
        assertFalse(stabilized.contains("965744444"), "可用块计数是易变监控量，必须剔除");
        assertFalse(stabilized.contains("1055762868"), "块总量数值列一并剔除，只留身份列");
        assertFalse(stabilized.contains(" 4%"), "用量百分比必须剔除");
    }

    @Test
    void repeatedRunsWithOnlyDfDriftProduceIdenticalFingerprintText() {
        String r1 = WorkloadFingerprintProbe.stabilizeDiskFacts(facts(36314952L, 965744444L, "4%"));
        String r2 = WorkloadFingerprintProbe.stabilizeDiskFacts(facts(36316100L, 965743296L, "4%"));
        String r3 = WorkloadFingerprintProbe.stabilizeDiskFacts(facts(36316172L, 965743224L, "4%"));

        assertEquals(r1, r2);
        assertEquals(r2, r3);
    }

    @Test
    void rotationalClassificationStillWorksAfterStabilization() {
        String stabilized = WorkloadFingerprintProbe.stabilizeDiskFacts(
                facts(36314952L, 965744444L, "4%"));
        String classification = WorkloadFingerprintProbe.classifyRotational(stabilized);
        assertTrue(classification != null && classification.contains("rotational(HDD"),
                "ROTA 行保留后仍应能分类: " + classification);
    }

    @Test
    void blankAndNonDfTextPassThrough() {
        assertEquals("", WorkloadFingerprintProbe.stabilizeDiskFacts(""));
        String errorSuffix = "[probe exit=1 stderr=boom]";
        assertEquals(errorSuffix, WorkloadFingerprintProbe.stabilizeDiskFacts(errorSuffix));
    }
}
