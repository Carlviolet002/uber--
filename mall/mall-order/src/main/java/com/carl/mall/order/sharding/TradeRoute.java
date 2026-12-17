package com.carl.mall.order.sharding;

/** 4 = 普通业务，0..3 = 秒杀槽。旧版六位随机数首位非零。 */
public final class TradeRoute {
    public static final int BIZ = 4;
    private TradeRoute() {}

    public static int slot(long userId, boolean flash) {
        if (!flash) return BIZ;
        // 小整数保留旧映射。雪花 ID 同时折叠序列、节点位和时间戳，避免低并发序列常为 0。
        if (userId < (1L << 22)) return Math.floorMod(userId, 4);
        long folded = userId;
        for (int shift = 12; shift < 64; shift += 10) folded ^= userId >>> shift;
        return (int) (folded & 3);
    }

    public static Integer decode(String no) {
        if (no == null || !no.matches("[0-9]{14}0[0-9]{5}[0-4]")) return null;
        return no.charAt(20) - '0';
    }

    public static String database(int slot) {
        if (slot < 0 || slot > BIZ) throw new IllegalArgumentException("Invalid trade slot " + slot);
        return slot == BIZ ? "biz" : "ds" + slot % 2;
    }
}
