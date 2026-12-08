package mk.galeb.booking.common;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactions that take the seat lock of a departure ({@code run_quota} row). Every one of them
 * locks in the same order: the departure's quota row first, then its orders. They run at READ
 * COMMITTED, so each sees what the previous holder of the lock committed, and are retried when
 * MySQL picks one as a deadlock victim or a lock wait times out.
 */
@Component
public class LockingTransactions {

	private static final Logger log = LoggerFactory.getLogger(LockingTransactions.class);

	private static final int ATTEMPTS = 3;

	private final TransactionTemplate template;

	public LockingTransactions(PlatformTransactionManager transactionManager) {
		this.template = new TransactionTemplate(transactionManager);
		this.template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	/**
	 * Runs {@code work} in its own transaction, up to three times on lock conflicts. Exceptions
	 * from the work roll the transaction back and reach the caller.
	 *
	 * @param what for the log, e.g. "order R3-1745 2026-12-20"
	 */
	public <T> T run(String what, Supplier<T> work) {
		for (int attempt = 1;; attempt++) {
			try {
				return template.execute(status -> work.get());
			}
			catch (PessimisticLockingFailureException e) {
				if (attempt >= ATTEMPTS) {
					throw e;
				}
				log.warn("Lock conflict on {}, retrying ({}/{})", what, attempt, ATTEMPTS);
			}
		}
	}

}
