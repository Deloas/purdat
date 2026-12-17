package com.maz.rehearsal.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指纹（规格 §4 fingerprint / AC-5）：相同可复现因子必须稳定一致；
 * 语句 hash 顺序、seed、env 变化必须改变指纹；不含时间/容器/端口（这些根本不是入参）。
 */
class FingerprintServiceTest {

    private static final List<String> STMT_HASHES =
            List.of("h1", "h2", "h3");

    private String fp(FingerprintService svc, List<String> hashes, long seed) {
        return svc.sha256(hashes, "8.0.46",
                "ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES", seed, "LOGICAL",
                "5e62f495baseline", 536870912L, "fsync", 200, "all");
    }

    @Test
    void sameInputsProduceSameSha256AcrossServiceInstances() {
        String a = fp(new FingerprintService(), STMT_HASHES, 42);
        String b = fp(new FingerprintService(), STMT_HASHES, 42);
        assertEquals(a, b);
        assertTrue(a.matches("[0-9a-f]{64}"), "必须是 sha256 hex: " + a);
    }

    @Test
    void seedAndStatementOrderChangeFingerprint() {
        String base = fp(new FingerprintService(), STMT_HASHES, 42);
        assertNotEquals(base, fp(new FingerprintService(), STMT_HASHES, 43));
        assertNotEquals(base, fp(new FingerprintService(), List.of("h3", "h2", "h1"), 42));
        assertNotEquals(base, fp(new FingerprintService(), List.of("h1", "h2"), 42));
    }

    @Test
    void environmentChangesFingerprint() {
        FingerprintService svc = new FingerprintService();
        String base = fp(svc, STMT_HASHES, 42);
        String differentEnv = svc.sha256(STMT_HASHES, "8.0.46",
                "ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES", 42, "LOGICAL",
                "5e62f495baseline", 1073741824L, "fsync", 200, "all");
        assertNotEquals(base, differentEnv);

        String differentVersion = svc.sha256(STMT_HASHES, "8.4.13",
                "ONLY_FULL_GROUP_BY,STRICT_TRANS_TABLES", 42, "LOGICAL",
                "5e62f495baseline", 536870912L, "fsync", 200, "all");
        assertNotEquals(base, differentVersion);
    }

    @Test
    void reproduceCommandContainsRunCodeAndSeed() {
        assertEquals("rehearse --run RH-20261217-0004 --seed 42",
                new FingerprintService().reproduceCommand("RH-20261217-0004", 42));
    }
}
