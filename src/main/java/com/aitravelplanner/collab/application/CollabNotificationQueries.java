package com.aitravelplanner.collab.application;

import com.aitravelplanner.collab.persistence.CollabRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Câu hỏi của module {@code notification} (rule 03 luật 4). */
@Component
public class CollabNotificationQueries {

    private final CollabRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CollabNotificationQueries(CollabRepository repository, TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.tx = tx;
        this.clock = clock;
    }

    /** Chuyến trong {@code tripIds} đang có lời mời còn hạn, chưa trả lời, gửi cho {@code account}. */
    public Set<UUID> tripsInviting(UUID account, Collection<UUID> tripIds) {
        return tx.execute(s -> repository.tripsInviting(account, tripIds, clock.instant()));
    }
}
