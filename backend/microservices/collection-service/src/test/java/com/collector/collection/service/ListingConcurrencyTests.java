package com.collector.collection.service;

import com.collector.collection.api.dto.PurchaseRequest;
import com.collector.collection.api.dto.UpdateCollectibleRequest;
import com.collector.collection.domain.Category;
import com.collector.collection.domain.CategoryArt;
import com.collector.collection.domain.Collectible;
import com.collector.collection.domain.ItemCondition;
import com.collector.collection.domain.ListingStatus;
import com.collector.collection.repository.CategoryRepository;
import com.collector.collection.repository.CollectibleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Achat et modification exécutés réellement en même temps, dans des transactions séparées :
 * l'annonce verrouillée par l'achat ne doit jamais être écrasée par une modification lue avant la vente.
 */
@SpringBootTest
class ListingConcurrencyTests {

    @Autowired
    private OrderService orders;

    @Autowired
    private CollectibleService collectibles;

    @Autowired
    private CollectibleRepository repository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionTemplate transactions;

    private final UUID seller = UUID.randomUUID();
    private final UUID buyer = UUID.randomUUID();
    private String category;
    private ExecutorService pool;

    @BeforeEach
    void prepare() {
        category = "cat" + UUID.randomUUID().toString().substring(0, 8);
        categoryRepository.save(new Category(category, CategoryArt.OTHER));
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void stop() {
        pool.shutdownNow();
    }

    @Test
    void anEditWaitsForTheLockHeldByASaleInProgress() throws Exception {
        UUID id = approvedListing();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        // « Achat » en cours : verrou pris, vente enregistrée seulement au moment de la validation.
        Future<?> sale = pool.submit(() -> transactions.executeWithoutResult(status -> {
            Collectible listing = repository.findByIdForUpdate(id).orElseThrow();
            locked.countDown();
            await(release);
            listing.markSold();
            repository.save(listing);
        }));
        assertTrue(locked.await(5, TimeUnit.SECONDS));

        Future<?> edit = pool.submit(() -> collectibles.update(id, seller, editRequest()));

        // Tant que la vente n'est pas validée, la modification attend.
        assertThrows(TimeoutException.class, () -> edit.get(500, TimeUnit.MILLISECONDS));

        release.countDown();
        sale.get(5, TimeUnit.SECONDS);

        // Elle reprend ensuite sur une annonce vendue : refus propre, rien n'est écrasé.
        ExecutionException refused = assertThrows(ExecutionException.class, () -> edit.get(5, TimeUnit.SECONDS));
        ResponseStatusException cause = assertInstanceOf(ResponseStatusException.class, refused.getCause());
        assertEquals(409, cause.getStatusCode().value());
        assertEquals(ListingStatus.SOLD, repository.findById(id).orElseThrow().getStatus());
    }

    @Test
    void aSaleAndAnEditStartedTogetherNeverPutASoldListingBackOnSale() throws Exception {
        for (int round = 0; round < 15; round++) {
            UUID id = approvedListing();
            CyclicBarrier start = new CyclicBarrier(2);

            Future<?> purchase = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return orders.purchase(buyer, new PurchaseRequest(id, "4242 4242 4242 4242", "Walaa Test", "12/40", "123"));
            });
            Future<Boolean> edit = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    collectibles.update(id, seller, editRequest());
                    return true;
                } catch (ResponseStatusException refused) {
                    return false;
                }
            });

            purchase.get(15, TimeUnit.SECONDS);
            edit.get(15, TimeUnit.SECONDS);

            assertEquals(ListingStatus.SOLD, repository.findById(id).orElseThrow().getStatus(),
                    "tour " + round + " : l'annonce vendue doit rester vendue");
        }
    }

    private UUID approvedListing() {
        Collectible listing = new Collectible(seller, "Montre de gousset", category, "Belle montre ancienne",
                new BigDecimal("20.00"), new BigDecimal("3.00"), ItemCondition.GOOD);
        listing.applyModeration(ListingStatus.APPROVED, null);
        return repository.save(listing).getId();
    }

    private UpdateCollectibleRequest editRequest() {
        return new UpdateCollectibleRequest("Montre de gousset modifiée", category, "Belle montre ancienne",
                new BigDecimal("20.00"), new BigDecimal("3.00"), ItemCondition.GOOD);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
