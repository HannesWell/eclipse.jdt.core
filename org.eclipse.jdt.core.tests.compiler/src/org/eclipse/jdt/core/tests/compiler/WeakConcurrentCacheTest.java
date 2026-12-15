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
package org.eclipse.jdt.core.tests.compiler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import junit.framework.Test;
import junit.framework.TestSuite;
import org.eclipse.jdt.core.tests.junit.extension.TestCase;
import org.eclipse.jdt.internal.core.util.WeakConcurrentCache;

public class WeakConcurrentCacheTest extends TestCase {

	public WeakConcurrentCacheTest(String name) {
		super(name);
	}

	public static Test suite() {
		TestSuite suite = new TestSuite(WeakConcurrentCacheTest.class.getPackageName());
		suite.addTest(new TestSuite(WeakConcurrentCacheTest.class));
		return suite;
	}

	public void testGetReturnsCanonicalEqualObject() {
		WeakConcurrentCache<String> cache = new WeakConcurrentCache<>(4);
		String first = "Aa";
		String equal = new String("Aa");
		String hashCollision = "BB";
		assertEquals(first.hashCode(), hashCollision.hashCode());

		assertSame(first, cache.get(first));
		assertSame(first, cache.get(equal));
		assertSame(hashCollision, cache.get(hashCollision));
		assertSame(hashCollision, cache.get(new String("BB")));
		assertNotSame(first, hashCollision);
	}

	public void testGetIfPresentDoesNotInsert() {
		WeakConcurrentCache<String> cache = new WeakConcurrentCache<>(4);
		assertNull(cache.getIfPresent("missing"));

		String canonical = "present";
		cache.get(canonical);
		assertSame(canonical, cache.getIfPresent(new String("present")));
		assertNull(cache.getIfPresent("still missing"));
	}

	public void testConcurrentGetReturnsSingleCanonicalObject() throws Exception {
		int threadCount = 8;
		WeakConcurrentCache<String> cache = new WeakConcurrentCache<>(4);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(threadCount);) {
			List<Future<String>> results = new ArrayList<>(threadCount);
			for (int i = 0; i < threadCount; i++) {
				results.add(executor.submit(() -> {
					String candidate = new String("concurrent");
					start.await();
					return cache.get(candidate);
				}));
			}
			start.countDown();
			String canonical = results.get(0).get();
			for (Future<String> result : results) {
				assertSame(canonical, result.get());
			}
		}
	}
}
