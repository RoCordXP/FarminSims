package com.farmingsimulator.util;

public final class Schedulers {

    private static final Boolean FOLIA = detectFolia();

    private Schedulers() {
    }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    public static SchedulerAdapter create() {
        return FOLIA ? new FoliaSchedulerAdapter() : new LegacySchedulerAdapter();
    }
}
