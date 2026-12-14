package com.pmd;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** For API tests of two changes happening at the same moment. */
public final class ConcurrentRequests {

    private ConcurrentRequests() {
    }

    /**
     * Runs {@code other} in a transaction, sends {@code request} from a second thread while that
     * transaction is still open, checks the request had to wait for it, then commits.
     */
    public static MvcResult whileHolding(PlatformTransactionManager transactions, Runnable other,
            Callable<MvcResult> request) throws Exception {
        CompletableFuture<MvcResult> sent = new CompletableFuture<>();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            other.run();
            Thread thread = new Thread(() -> {
                try {
                    sent.complete(request.call());
                } catch (Exception e) {
                    sent.completeExceptionally(e);
                }
            });
            thread.start();
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertThat(sent).as("the request should wait for the other transaction").isNotDone();
        });
        return sent.get(10, TimeUnit.SECONDS);
    }
}
