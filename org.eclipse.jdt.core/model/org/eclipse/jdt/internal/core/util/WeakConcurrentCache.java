/*******************************************************************************
 * Copyright (c) 2026 Hannes Wellmann and others.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Hannes Wellmann - initial API and implementation
 *******************************************************************************/

package org.eclipse.jdt.internal.core.util;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class WeakConcurrentCache<T> {

	private static final class WeakElement<T> extends WeakReference<T> {
		private final int hash;

		WeakElement(T object, ReferenceQueue<T> queue) {
			super(object, queue);
			this.hash = object.hashCode();
		}

		@Override
		public int hashCode() {
			// It is essential that the hash value does not change if the referenced object is garbage collected, to be
			// able to remove this element from the map after the referent was gc'ed.
			return this.hash;
		}

		@Override
		public boolean equals(Object other) {
			if (this == other) {
				return true;
			}
			if (!(other instanceof WeakElement<?> key)) {
				return false;
			}
			Object otherObject = key.get();
			Object object = get();
			return object != null && otherObject != null && object.equals(otherObject);
		}

		@Override
		public String toString() {
			T value = get();
			return value == null ? "[reclaimed]" : value.toString(); //$NON-NLS-1$
		}
	}

	private final ReferenceQueue<T> queue = new ReferenceQueue<>();
	private final Map<WeakElement<T>, WeakElement<T>> entries;

	public WeakConcurrentCache(int expectedSize) {
		this.entries = new ConcurrentHashMap<>(expectedSize * 4 / 3 + 1);
	}

	/**
	 * Returns the equal element contained in this cache that is equal to the given {@code object} or the {@code object}
	 * itself if this cache didn't contain an equal element and that {@code object} was added to this cache.
	 *
	 * @param object
	 *                   the object for which the cached element is returned
	 * @return the cached element equal or identical to the given object
	 */
	public T get(T object) {
		Objects.requireNonNull(object);
		drainOnAccess();
		try {
			while (true) {
				WeakElement<T> probe = new WeakElement<>(object, this.queue);
				WeakElement<T> element = this.entries.get(probe);
				if (element == null) {
					element = this.entries.putIfAbsent(probe, probe);
					if (element == null) {
						return object;
					}
				}
				T value = element.get();
				if (value != null) {
					return value;
				}
				// The referent was collected during the lookup.
				this.entries.remove(element, element);
			}
		} finally {
			Reference.reachabilityFence(object);
		}
	}

	public T getIfPresent(T object) {
		Objects.requireNonNull(object);
		drainOnAccess();
		WeakElement<T> probe = new WeakElement<>(object, null);
		WeakElement<T> element = this.entries.get(probe);
		if (element != null) {
			return element.get();
		}
		return null;
	}

	/** Removes all entries already enqueued for cleanup. */
	public void cleanUp() {
		drainQueue(Integer.MAX_VALUE);
	}

	private void drainOnAccess() {
		drainQueue(32);
	}

	private void drainQueue(int limit) {
		for (int i = 0; i < limit; i++) {
			Reference<? extends T> element = this.queue.poll();
			if (element == null) {
				return; // empty queue, exit.
			}
			this.entries.remove(element, element);
			// System.out.println("Removed from cache: " + element);
		}
	}

	@Override
	public String toString() {
		cleanUp();
		return this.entries.keySet().stream() //
				.map(Reference::get).filter(Objects::nonNull).map(Object::toString) //
				.collect(Collectors.joining(", ", "[", "]")); //$NON-NLS-1$//$NON-NLS-2$//$NON-NLS-3$
	}
}