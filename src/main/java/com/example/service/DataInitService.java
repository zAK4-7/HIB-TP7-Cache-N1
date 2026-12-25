package com.example.service;

import com.example.model.Auteur;
import com.example.model.Livre;
import com.example.util.JpaUtil;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;

/** Seeds authors and books so the N+1 problem is visible on a real data set. */
public class DataInitService {

    public static final int AUTEUR_COUNT = 20;
    public static final int LIVRES_PAR_AUTEUR = 5;

    public void init() {
        EntityManager em = JpaUtil.getFactory().createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            Long existing = em.createQuery("select count(a) from Auteur a", Long.class).getSingleResult();
            if (existing != null && existing > 0) {
                tx.rollback();
                return;
            }
            for (int i = 1; i <= AUTEUR_COUNT; i++) {
                Auteur auteur = new Auteur("Auteur " + i);
                for (int j = 1; j <= LIVRES_PAR_AUTEUR; j++) {
                    auteur.ajouterLivre(new Livre("Livre " + i + "-" + j));
                }
                em.persist(auteur);
            }
            tx.commit();
        } catch (RuntimeException ex) {
            if (tx.isActive()) {
                tx.rollback();
            }
            throw ex;
        } finally {
            em.close();
        }
    }

    public void clear() {
        EntityManager em = JpaUtil.getFactory().createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            em.createQuery("delete from Livre").executeUpdate();
            em.createQuery("delete from Auteur").executeUpdate();
            tx.commit();
        } finally {
            em.close();
        }
    }
}
