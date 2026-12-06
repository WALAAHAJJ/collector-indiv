package com.collector.collection.service;

import com.collector.collection.api.dto.CollectibleResponse;
import com.collector.collection.api.dto.CreateCollectibleRequest;
import com.collector.collection.api.dto.UpdateCollectibleRequest;
import com.collector.collection.domain.Category;
import com.collector.collection.domain.Collectible;
import com.collector.collection.domain.ListingPhoto;
import com.collector.collection.domain.ListingStatus;
import com.collector.collection.domain.PhotoFormat;
import com.collector.collection.events.ListingEventPublisher;
import com.collector.collection.events.ListingStatusEvent;
import com.collector.collection.repository.CollectibleRepository;
import com.collector.collection.repository.ListingPhotoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class CollectibleService {

    private final CollectibleRepository repository;
    private final ListingPhotoRepository photoRepository;
    private final ModerationService moderationService;
    private final CategoryService categoryService;
    private final ListingEventPublisher eventPublisher;

    public CollectibleService(
            CollectibleRepository repository,
            ListingPhotoRepository photoRepository,
            ModerationService moderationService,
            CategoryService categoryService,
            ListingEventPublisher eventPublisher
    ) {
        this.repository = repository;
        this.photoRepository = photoRepository;
        this.moderationService = moderationService;
        this.categoryService = categoryService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Crée une annonce. Une annonce refusée par la modération est enregistrée (le vendeur voit le motif dans
     * « Mes annonces »). Si le vendeur recommence avec le même nom, on met à jour cette annonce refusée au lieu
     * d'en créer une nouvelle : sinon chaque tentative laisserait un doublon.
     */
    @Transactional
    public CollectibleResponse create(UUID ownerId, CreateCollectibleRequest request) {
        Category category = categoryService.requireByName(request.category());

        Collectible previousAttempt = repository
                .findFirstByOwnerIdAndStatusAndNameIgnoreCaseOrderByCreatedAtDesc(
                        ownerId, ListingStatus.REJECTED, request.name().trim())
                .orElse(null);

        if (previousAttempt != null) {
            previousAttempt.updateDetails(
                    request.name(),
                    category.getName(),
                    request.description(),
                    request.price(),
                    request.shippingCost(),
                    request.condition()
            );
            moderate(previousAttempt);

            Collectible retried = repository.save(previousAttempt);

            // Toujours refusée : rien n'a changé pour le vendeur, pas de seconde notification de refus.
            if (retried.getStatus() != ListingStatus.REJECTED) {
                publishStatus(retried);
            }

            return toResponse(retried);
        }

        Collectible collectible = new Collectible(
                ownerId,
                request.name(),
                category.getName(),
                request.description(),
                request.price(),
                request.shippingCost(),
                request.condition()
        );
        moderate(collectible);

        Collectible saved = repository.save(collectible);
        publishStatus(saved);

        return toResponse(saved);
    }

    public List<CollectibleResponse> findByOwnerId(UUID ownerId) {
        return repository.findByOwnerId(ownerId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<CollectibleResponse> findCatalog(String category, String search) {
        return repository.searchCatalog(
                        ListingStatus.APPROVED,
                        category == null ? "" : category.trim(),
                        search == null ? "" : search.trim()
                )
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Fiche publique d'une annonce, pour la page de détail : visible tant qu'elle est approuvée,
     * et aussi une fois vendue (le lien partagé affiche alors « Vendue » au lieu d'une erreur).
     * Une annonce en attente ou refusée n'existe pas pour le public.
     */
    public CollectibleResponse findPublic(UUID id) {
        Collectible collectible = findEntityById(id);

        if (collectible.getStatus() != ListingStatus.APPROVED && collectible.getStatus() != ListingStatus.SOLD) {
            throw notFound();
        }

        return toResponse(collectible);
    }

    public CollectibleResponse findById(UUID id, UUID currentUserId) {
        Collectible collectible = findEntityById(id);

        boolean isOwner = collectible.getOwnerId().equals(currentUserId);
        boolean isPublic = collectible.getStatus() == ListingStatus.APPROVED;

        if (!isOwner && !isPublic) {
            throw notFound();
        }

        return toResponse(collectible);
    }

    /**
     * Modifie une annonce du propriétaire. L'annonce est verrouillée comme lors d'un achat : une modification
     * et un achat simultanés se suivent au lieu de s'écraser (la modification arrive alors sur une annonce vendue
     * et reçoit un refus 409).
     */
    @Transactional
    public CollectibleResponse update(
            UUID id,
            UUID currentUserId,
            UpdateCollectibleRequest request
    ) {
        Collectible collectible = findOwnedEntity(id, currentUserId);
        Category category = categoryService.requireByName(request.category());
        ListingStatus previousStatus = collectible.getStatus();

        collectible.updateDetails(
                request.name(),
                category.getName(),
                request.description(),
                request.price(),
                request.shippingCost(),
                request.condition()
        );
        moderate(collectible);

        Collectible saved = repository.save(collectible);

        if (saved.getStatus() != previousStatus) {
            publishStatus(saved);
        }

        return toResponse(saved);
    }

    @Transactional
    public void delete(UUID id, UUID currentUserId) {
        Collectible collectible = findOwnedEntity(id, currentUserId);
        photoRepository.deleteById(id);
        repository.delete(collectible);
    }

    /** Ajoute ou remplace la photo d'une annonce de l'utilisateur. Le format est lu dans le contenu du fichier. */
    @Transactional
    public CollectibleResponse savePhoto(UUID id, UUID currentUserId, byte[] data) {
        Collectible collectible = findOwnedEntity(id, currentUserId);

        if (data.length > PhotoFormat.MAX_BYTES) {
            throw new ResponseStatusException(
                    HttpStatusCode.valueOf(413), "La photo dépasse 1 Mo.");
        }

        String contentType = PhotoFormat.detect(data).orElseThrow(() ->
                new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Format de photo non pris en charge : JPEG, PNG ou WebP."));

        photoRepository.save(new ListingPhoto(id, contentType, data));
        collectible.markPhoto(true);

        return toResponse(repository.save(collectible));
    }

    @Transactional
    public CollectibleResponse deletePhoto(UUID id, UUID currentUserId) {
        Collectible collectible = findOwnedEntity(id, currentUserId);

        photoRepository.deleteById(id);
        collectible.markPhoto(false);

        return toResponse(repository.save(collectible));
    }

    /**
     * Lit la photo d'une annonce. Les annonces approuvées ou vendues sont publiques ; les autres
     * ne sont visibles que par leur propriétaire et par les administrateurs.
     * {@code currentUserId} vaut {@code null} pour un visiteur non connecté.
     */
    public ListingPhoto findPhoto(UUID id, UUID currentUserId, boolean admin) {
        Collectible collectible = findEntityById(id);

        boolean isOwner = currentUserId != null && collectible.getOwnerId().equals(currentUserId);
        // Comme la fiche publique, la photo reste visible une fois l'annonce vendue (« Vendue » avec son image).
        boolean isPublic = collectible.getStatus() == ListingStatus.APPROVED || collectible.getStatus() == ListingStatus.SOLD;

        if (!(admin || isOwner || isPublic) || !collectible.hasPhoto()) {
            throw notFound();
        }

        return photoRepository.findById(id).orElseThrow(this::notFound);
    }

    public List<CollectibleResponse> findByStatus(ListingStatus status) {
        return repository.findByStatus(status)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public CollectibleResponse approve(UUID id) {
        Collectible collectible = requireNotSold(lockEntityById(id));
        ListingStatus previousStatus = collectible.getStatus();
        collectible.applyModeration(ListingStatus.APPROVED, null);

        Collectible saved = repository.save(collectible);

        if (previousStatus != ListingStatus.APPROVED) {
            publishStatus(saved);
        }

        return toResponse(saved);
    }

    @Transactional
    public CollectibleResponse reject(UUID id, String reason) {
        Collectible collectible = requireNotSold(lockEntityById(id));
        ListingStatus previousStatus = collectible.getStatus();
        collectible.applyModeration(ListingStatus.REJECTED, reason);

        Collectible saved = repository.save(collectible);

        if (previousStatus != ListingStatus.REJECTED) {
            publishStatus(saved);
        }

        return toResponse(saved);
    }

    @Transactional
    public void deleteAsAdmin(UUID id) {
        Collectible collectible = requireNotSold(lockEntityById(id));
        photoRepository.deleteById(id);
        repository.delete(collectible);
    }

    /** Dans une transaction, l'événement part après la validation : pas de message pour une modification annulée. */
    private void publishStatus(Collectible collectible) {
        ListingStatusEvent event = new ListingStatusEvent(
                collectible.getId(),
                collectible.getOwnerId(),
                collectible.getName(),
                collectible.getStatus(),
                collectible.getModerationReason(),
                Instant.now()
        );

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    eventPublisher.publish(event);
                }
            });
        } else {
            eventPublisher.publish(event);
        }
    }

    private void moderate(Collectible collectible) {
        ModerationResult result = moderationService.evaluate(
                collectible.getName(),
                collectible.getDescription(),
                collectible.getPrice()
        );
        collectible.applyModeration(result.status(), result.reason());
    }

    private Collectible findOwnedEntity(UUID id, UUID currentUserId) {
        Collectible collectible = lockEntityById(id);

        if (!collectible.getOwnerId().equals(currentUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Accès refusé");
        }

        return requireNotSold(collectible);
    }

    /**
     * Une annonce vendue est figée : la modifier ou la supprimer fausserait la commande, et la
     * modération la remettrait en vente (applyModeration écrase le statut).
     */
    private Collectible requireNotSold(Collectible collectible) {
        if (collectible.getStatus() == ListingStatus.SOLD) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cette annonce est vendue : elle n'est plus modifiable.");
        }

        return collectible;
    }

    /**
     * Lit l'annonce en la verrouillant jusqu'à la fin de la transaction, comme l'achat : toute écriture
     * (modification, modération, photo, suppression) passe par là, jamais par une lecture sans verrou.
     */
    private Collectible lockEntityById(UUID id) {
        return repository.findByIdForUpdate(id).orElseThrow(this::notFound);
    }

    private Collectible findEntityById(UUID id) {
        return repository.findById(id).orElseThrow(this::notFound);
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Objet introuvable");
    }

    private CollectibleResponse toResponse(Collectible collectible) {
        return new CollectibleResponse(
                collectible.getId(),
                collectible.getOwnerId(),
                collectible.getName(),
                collectible.getCategory(),
                collectible.getDescription(),
                collectible.getPrice(),
                collectible.getShippingCost(),
                collectible.getCondition(),
                collectible.getStatus(),
                collectible.getModerationReason(),
                collectible.hasPhoto(),
                collectible.getCreatedAt()
        );
    }
}
