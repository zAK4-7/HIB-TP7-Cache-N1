package com.example.service;

import com.example.util.JpaUtil;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;

/**
 * Snapshot of the Hibernate statistics for one measurement window. The number
 * of prepared statements is the direct evidence of the N+1 problem.
 */
public record QueryStats(long statements, long entityHits, long entityMisses,
                         long secondLevelHits, long secondLevelMisses, long nanos) {

    public static Statistics statistics() {
        EntityManagerFactory emf = JpaUtil.getFactory();
        return emf.unwrap(SessionFactory.class).getStatistics();
    }

    public String summary() {
        return String.format("statements=%d, L2 hits=%d, L2 misses=%d, %d ms",
                statements, secondLevelHits, secondLevelMisses, nanos / 1_000_000);
    }
}
