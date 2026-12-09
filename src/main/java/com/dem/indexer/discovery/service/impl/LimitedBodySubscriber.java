package com.dem.indexer.discovery.service.impl;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicReference;

final class LimitedBodySubscriber implements Flow.Subscriber<List<ByteBuffer>> {

    static final class BodyTooLargeException extends RuntimeException {
        BodyTooLargeException(int maxBytes) {
            super("body exceeds " + maxBytes + " bytes", null, false, false);
        }
    }

    private final int maxBytes;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> body = new CompletableFuture<>();
    private final AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();

    LimitedBodySubscriber(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    static LimitedBodySubscriber discarding() {
        LimitedBodySubscriber subscriber = new LimitedBodySubscriber(0);
        subscriber.cancel();
        return subscriber;
    }

    CompletableFuture<byte[]> body() {
        return body;
    }

    void cancel() {
        body.completeExceptionally(new CancellationException("body read cancelled"));
        cancelSubscription();
    }

    @Override
    public void onSubscribe(Flow.Subscription newSubscription) {
        if (!subscription.compareAndSet(null, newSubscription) || body.isDone()) {
            newSubscription.cancel();
            return;
        }
        newSubscription.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
        if (body.isDone()) {
            return;
        }
        for (ByteBuffer item : items) {
            if (buffer.size() + item.remaining() > maxBytes) {
                body.completeExceptionally(new BodyTooLargeException(maxBytes));
                cancelSubscription();
                return;
            }
            byte[] chunk = new byte[item.remaining()];
            item.get(chunk);
            buffer.writeBytes(chunk);
        }
        subscription.get().request(1);
    }

    @Override
    public void onError(Throwable throwable) {
        body.completeExceptionally(throwable);
    }

    @Override
    public void onComplete() {
        body.complete(buffer.toByteArray());
    }

    private void cancelSubscription() {
        Flow.Subscription current = subscription.get();
        if (current != null) {
            current.cancel();
        }
    }
}
