package com.propertyhub.subscription.application;

import com.propertyhub.subscription.domain.SubscriptionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Serialises every checkout and payment settlement of one user (REQ-005 r8): {@code SELECT ... FOR
 * UPDATE} on the user's {@code subscription_accounts} row, held until the caller's transaction
 * ends. A missing row is created first in its own committed transaction, so the lock is always
 * taken on an existing row (no gap locks, no deadlock between two first purchases). Call it once,
 * first, in the transaction. Lock order everywhere: this row, then the payment row, then the user's
 * purchase rows.
 */
@Component
class UserLock {

  private final SubscriptionRepository subscriptions;
  private final TransactionTemplate newTx;

  UserLock(SubscriptionRepository subscriptions, PlatformTransactionManager transactionManager) {
    this.subscriptions = subscriptions;
    this.newTx = new TransactionTemplate(transactionManager);
    this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  void lock(long userId) {
    // Non-locking check first: a locking read of a missing row would take a gap lock that blocks
    // the insert below (which runs on another connection).
    if (subscriptions.countAccount(userId) == 0) {
      newTx.executeWithoutResult(s -> subscriptions.createAccount(userId));
    }
    if (subscriptions.lockAccount(userId).isEmpty()) {
      throw new IllegalStateException("subscription account row missing");
    }
  }
}
