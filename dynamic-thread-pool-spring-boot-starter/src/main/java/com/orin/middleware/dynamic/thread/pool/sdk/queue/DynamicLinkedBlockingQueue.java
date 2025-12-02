package com.orin.middleware.dynamic.thread.pool.sdk.queue;

import java.io.Serializable;
import java.util.AbstractQueue;
import java.util.Collection;
import java.util.Iterator;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 可动态调整容量的队列，线程安全、行为等同于 LinkedBlockingQueue，但允许在运行时调用 setCapacity() 修改容量，缩容通过限制未来入队实现不强制丢数据
 * @param <E>
 */
public class DynamicLinkedBlockingQueue<E> extends AbstractQueue<E> implements BlockingQueue<E>, Serializable {

    /**
     * 链表结构
     */
    private final transient Node<E> head;
    /**
     * 两把锁（和 LinkedBlockingQueue 完全一致）
     */
    private final ReentrantLock takeLock = new ReentrantLock();
    private final Condition notEmpty = takeLock.newCondition();
    private final ReentrantLock putLock = new ReentrantLock();
    private final Condition notFull = putLock.newCondition();
    /**
     * 当前允许的最大容量（可动态调整）
     */
    private volatile int capacity;
    /**
     * 当前 size
     */
    private int count;
    private transient Node<E> last;
    public DynamicLinkedBlockingQueue(int initialCapacity) {
        if (initialCapacity <= 0) {
            throw new IllegalArgumentException();
        }
        this.capacity = initialCapacity;
        last = head = new Node<>(null);
    }

    public int getCapacity() {
        return capacity;
    }

    /**
     * 动态调整 queue 容量
     *
     * @param newCapacity
     */
    public void setCapacity(int newCapacity) {
        if (newCapacity <= 0) {
            throw new IllegalArgumentException();
        }
        putLock.lock();
        try {
            this.capacity = newCapacity;
            // 唤醒等待入队的线程，让它们重新判断容量
            notFull.signalAll();
        } finally {
            putLock.unlock();
        }
    }

    private void enqueue(Node<E> node) {
        last = last.next = node;
    }

    private E dequeue() {
        Node<E> first = head.next;
        head.next = first.next;
        if (last == first) {
            last = head;
        }
        return first.item;
    }

    @Override
    public void put(E e) throws InterruptedException {
        if (e == null) {
            throw new NullPointerException();
        }
        int c;

        Node<E> node = new Node<>(e);
        final ReentrantLock putLock = this.putLock;

        putLock.lockInterruptibly();
        try {
            while (count >= capacity) {
                notFull.await();
            }
            enqueue(node);
            c = ++count;
            if (c < capacity) {
                notFull.signal();
            }
        } finally {
            putLock.unlock();
        }

        if (c == 1) {
            takeLock.lock();
            try {
                notEmpty.signal();
            } finally {
                takeLock.unlock();
            }
        }
    }

    @Override
    public boolean offer(E e, long timeout, TimeUnit unit)
            throws InterruptedException {
        if (e == null) {
            throw new NullPointerException();
        }
        long nanos = unit.toNanos(timeout);
        int c;

        Node<E> node = new Node<>(e);
        final ReentrantLock putLock = this.putLock;

        putLock.lockInterruptibly();
        try {
            while (count >= capacity) {
                if (nanos <= 0) {
                    return false;
                }
                nanos = notFull.awaitNanos(nanos);
            }
            enqueue(node);
            c = ++count;
            if (c < capacity) {
                notFull.signal();
            }
        } finally {
            putLock.unlock();
        }

        if (c == 1) {
            takeLock.lock();
            try {
                notEmpty.signal();
            } finally {
                takeLock.unlock();
            }
        }

        return true;
    }

    @Override
    public boolean offer(E e) {
        if (e == null) {
            throw new NullPointerException();
        }
        final ReentrantLock putLock = this.putLock;
        putLock.lock();
        try {
            if (count >= capacity) {
                return false;
            }
            enqueue(new Node<>(e));
            int c = ++count;
            if (c < capacity) {
                notFull.signal();
            }
            if (c == 1) {
                takeLock.lock();
                try {
                    notEmpty.signal();
                } finally {
                    takeLock.unlock();
                }
            }
            return true;
        } finally {
            putLock.unlock();
        }
    }

    @Override
    public E take() throws InterruptedException {
        E x;
        int c;

        final ReentrantLock takeLock = this.takeLock;
        takeLock.lockInterruptibly();
        try {
            while (count == 0) {
                notEmpty.await();
            }
            x = dequeue();
            c = --count;
            if (c > 0) {
                notEmpty.signal();
            }
        } finally {
            takeLock.unlock();
        }

        if (c == capacity - 1) {
            putLock.lock();
            try {
                notFull.signal();
            } finally {
                putLock.unlock();
            }
        }

        return x;
    }

    @Override
    public E poll(long timeout, TimeUnit unit)
            throws InterruptedException {
        E x;
        int c;

        long nanos = unit.toNanos(timeout);
        final ReentrantLock takeLock = this.takeLock;
        takeLock.lockInterruptibly();
        try {
            while (count == 0) {
                if (nanos <= 0) {
                    return null;
                }
                nanos = notEmpty.awaitNanos(nanos);
            }
            x = dequeue();
            c = --count;
            if (c > 0) {
                notEmpty.signal();
            }
        } finally {
            takeLock.unlock();
        }

        if (c == capacity - 1) {
            putLock.lock();
            try {
                notFull.signal();
            } finally {
                putLock.unlock();
            }
        }

        return x;
    }

    @Override
    public E poll() {
        final ReentrantLock takeLock = this.takeLock;
        takeLock.lock();
        try {
            if (count == 0) {
                return null;
            }
            E x = dequeue();
            int c = --count;
            if (c > 0) {
                notEmpty.signal();
            }
            if (c == capacity - 1) {
                putLock.lock();
                try {
                    notFull.signal();
                } finally {
                    putLock.unlock();
                }
            }
            return x;
        } finally {
            takeLock.unlock();
        }
    }

    @Override
    public E peek() {
        final ReentrantLock takeLock = this.takeLock;
        takeLock.lock();
        try {
            return (count == 0) ? null : head.next.item;
        } finally {
            takeLock.unlock();
        }
    }

    @Override
    public int size() {
        takeLock.lock();
        putLock.lock();
        try {
            return count;
        } finally {
            putLock.unlock();
            takeLock.unlock();
        }
    }

    /**
     * 队列剩余可用容量，如果 capacity 被修改为了小于当前队列中的待处理任务数量的值，会出现负数，不是bug
     *
     * @return
     */
    @Override
    public int remainingCapacity() {
        return capacity - size();
    }

    @Override
    public Iterator<E> iterator() {
        throw new UnsupportedOperationException("iterator not supported");
    }

    @Override
    public int drainTo(Collection<? super E> c) {
        throw new UnsupportedOperationException("drainTo not implemented");
    }

    @Override
    public int drainTo(Collection<? super E> c, int maxElements) {
        throw new UnsupportedOperationException("drainTo not implemented");
    }

    static class Node<E> {
        E item;
        Node<E> next;

        Node(E x) {
            item = x;
        }
    }
}
