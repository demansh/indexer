package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;

class LimitedBodySubscriberTest {

    private static final int MAX_BYTES = 10;

    private final RecordingSubscription subscription = new RecordingSubscription();
    private final LimitedBodySubscriber subscriber = new LimitedBodySubscriber(MAX_BYTES);

    @Test
    void completesWithWholeBodyUnderLimit() {
        // GIVEN a subscribed subscriber
        subscriber.onSubscribe(subscription);

        // WHEN a body under the limit arrives and completes
        subscriber.onNext(List.of(bytes(4), bytes(3)));
        subscriber.onComplete();

        // THEN the whole body is returned and the subscription is not cancelled
        assertThat(subscriber.body()).isCompletedWithValueMatching(body -> body.length == 7);
        assertThat(subscription.isCancelled).isFalse();
    }

    @Test
    void truncatesBodyAtLimitAndCancelsRest() {
        // GIVEN a subscribed subscriber
        subscriber.onSubscribe(subscription);

        // WHEN chunks exceeding the limit arrive
        subscriber.onNext(List.of(bytes(6), bytes(6), bytes(6)));
        subscriber.onNext(List.of(bytes(6)));

        // THEN only the limit is kept, the rest is cancelled and no more is requested
        assertThat(subscriber.body()).isCompletedWithValueMatching(body -> body.length == MAX_BYTES);
        assertThat(subscription.isCancelled).isTrue();
        assertThat(subscription.requested).isEqualTo(1);
    }

    @Test
    void completesAtExactLimitWithoutWaitingForEnd() {
        // GIVEN a subscribed subscriber
        subscriber.onSubscribe(subscription);

        // WHEN exactly the limit arrives
        subscriber.onNext(List.of(bytes(MAX_BYTES)));

        // THEN the body is complete and the rest is cancelled
        assertThat(subscriber.body()).isCompletedWithValueMatching(body -> body.length == MAX_BYTES);
        assertThat(subscription.isCancelled).isTrue();
    }

    @Test
    void failsWhenBodyCannotBeRead() {
        // GIVEN a subscribed subscriber that received part of the body
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(bytes(3)));

        // WHEN the connection fails
        subscriber.onError(new IOException("connection reset"));

        // THEN the body fails
        assertThat(subscriber.body()).isCompletedExceptionally();
    }

    private static ByteBuffer bytes(int size) {
        return ByteBuffer.wrap(new byte[size]);
    }

    private static final class RecordingSubscription implements Flow.Subscription {

        private long requested;
        private boolean isCancelled;

        @Override
        public void request(long count) {
            requested += count;
        }

        @Override
        public void cancel() {
            isCancelled = true;
        }
    }
}
