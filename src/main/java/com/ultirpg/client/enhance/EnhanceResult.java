package com.ultirpg.client.enhance;

public enum EnhanceResult {
    SUCCESS("enhance.ultirpg.success", 0xFFFFD76A),
    FAILURE("enhance.ultirpg.failure", 0xFFB9B3C4),
    CRITICAL_FAILURE("enhance.ultirpg.critical_failure", 0xFFE0523F);

    final String key;
    final int color;

    EnhanceResult(String key, int color) {
        this.key = key;
        this.color = color;
    }
}
