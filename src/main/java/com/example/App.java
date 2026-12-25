package com.example;

import java.util.List;

import com.example.model.Auteur;
import com.example.service.DataInitService;
import com.example.service.PerformanceService;
import com.example.service.QueryStats;
import com.example.util.JpaUtil;

import jakarta.persistence.EntityManager;

/**
 * Runs the four read strategies on the same data and prints the SQL statement
 * count for each, which is the measurable effect of JOIN FETCH, Entity Graph and
 * the second level cache.
 */
public final class App {

    public static void main(String[] args) {
        try {
            DataInitService init = new DataInitService();
            init.init();
            PerformanceService perf = new PerformanceService();

            System.out.println("=== Dataset: " + DataInitService.AUTEUR_COUNT + " authors x "
                    + DataInitService.LIVRES_PAR_AUTEUR + " books ===");
            System.out.println();

            // warm the persistence unit so the first call is not penalised
            perf.withoutOptimisation();

            System.out.println("=== 1. Naive read (N+1) ===");
            QueryStats n1 = perf.withoutOptimisation();
            System.out.println("  " + n1.summary());

            System.out.println();
            System.out.println("=== 2. JOIN FETCH ===");
            QueryStats joinFetch = perf.withJoinFetch();
            System.out.println("  " + joinFetch.summary());

            System.out.println();
            System.out.println("=== 3. Entity Graph ===");
            QueryStats graph = perf.withEntityGraph();
            System.out.println("  " + graph.summary());

            System.out.println();
            System.out.println("=== 4. Second level cache (same entity read twice) ===");
            Long firstId;
            EntityManager em = JpaUtil.getFactory().createEntityManager();
            try {
                List<Auteur> all = em.createQuery("SELECT a FROM Auteur a ORDER BY a.id", Auteur.class)
                        .setMaxResults(1).getResultList();
                firstId = all.get(0).getId();
            } finally {
                em.close();
            }
            QueryStats cached = perf.readByIdWithCache(firstId);
            System.out.println("  " + cached.summary());

            System.out.println();

            System.out.println("=== 5. N+1 measured WITHOUT any cache ===");
            long naiveNoCache = perf.naiveStatementCountWithoutCache();
            long joinFetchNoCache = perf.joinFetchStatementCountWithoutCache();
            System.out.println("  naive read (no cache) : " + naiveNoCache + " SQL statements");
            System.out.println("  JOIN FETCH  (no cache) : " + joinFetchNoCache + " SQL statement(s)");
            System.out.println("  -> N+1 overhead: " + (naiveNoCache - joinFetchNoCache)
                    + " extra round trips for " + DataInitService.AUTEUR_COUNT + " authors");
            System.out.println("=== Summary ===");
            System.out.printf("  naive=%d statements, join fetch=%d, entity graph=%d%n",
                    n1.statements(), joinFetch.statements(), graph.statements());
            System.out.printf("  cache: %d L2 hits for 2 reads of the same id%n",
                    cached.secondLevelHits());
        } finally {
            JpaUtil.shutdown();
        }
    }

    private App() {
    }
}
