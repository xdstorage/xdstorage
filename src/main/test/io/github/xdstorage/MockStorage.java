/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package io.github.xdstorage;

import io.github.xdstorage.exceptions.XdStorageConnectionException;
import io.github.xdstorage.exceptions.XdStorageException;
import io.github.xdstorage.transaction.IXdStorageTransaction;
import io.github.xdstorage.transaction.IXdStorageTransactionManager;
import io.github.xdstorage.trigger.IXdStorageTrigger;

import java.util.Collection;

public class MockStorage implements IXdStorage {

    @Override
    public String getName() {
        return null;
    }

    @Override
    public io.github.xdstorage.metrics.XdStorageMetrics getMetrics() {
        return new io.github.xdstorage.metrics.XdStorageMetrics();
    }

    @Override
    public <T> void registerTrigger(IXdStorageTrigger<T> trigger) {

    }

    @Override
    public IXdStorageTransaction beginTransaction(long timeout) {
        return null;
    }

    @Override
    public IXdStorageTransaction beginTransaction() {
        return null;
    }

    @Override
    public IXdStorageTransaction beginTransaction(IXdStorageTransaction transaction) {
        return null;
    }

    @Override
    public IXdStorageTransaction beginTransaction(IXdStorageTransaction transaction, long timeout) {
        return null;
    }

    @Override
    public void commitTransaction(IXdStorageTransaction transaction) throws XdStorageException {

    }

    @Override
    public void rollbackTransaction(IXdStorageTransaction transaction) {

    }

    @Override
    public void save(Object object) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void save(Object object, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public void save(Collection<?> objects) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void save(Collection<?> objects, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public boolean has(Class<?> cl, Object id) throws XdStorageException, XdStorageConnectionException {
        return true;
    }

    @Override
    public boolean has(Class<?> cl, Object id, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        return true;
    }

    @Override
    public void load(Object reference) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void load(Object reference, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public <T> T load(Class<T> cl, Object id) throws XdStorageException, XdStorageConnectionException {
        return null;
    }

    @Override
    public <T> T load(Class<T> cl, Object id, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        return null;
    }

    @Override
    public void load(Collection<?> references) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void load(Collection<?> references, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public <T> Collection<T> load(Class<T> cl) throws XdStorageException, XdStorageConnectionException {
        return null;
    }

    @Override
    public <T> Collection<T> load(Class<T> cl, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {
        return null;
    }

    @Override
    public void update(Object object) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void update(Object object, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public void update(Collection<?> objects) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void update(Collection<?> objects, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public void delete(Object reference) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void delete(Object reference, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public void delete(Collection<?> references) throws XdStorageException, XdStorageConnectionException {

    }

    @Override
    public void delete(Collection<?> references, IXdStorageTransaction transaction) throws XdStorageException,
            XdStorageConnectionException {

    }

    @Override
    public IXdStorageTransactionManager getTransactionManager() {
        return null;
    }

    @Override
    public void shutdown() {

    }

    @Override
    public void checkpoint() {

    }

    @Override
    public <T> java.util.List<io.github.xdstorage.XdStorageVectorHit> findNearest(final Class<T> cl,
            final float[] query, final int k, final IXdStorageTransaction transaction) {
        return new java.util.ArrayList<>();
    }

    /** 86 VECTOR: declared on IXdFileStorage (this mock implements IXdStorage only). */
    public <T> java.util.List<io.github.xdstorage.XdStorageVectorHit> findNearest(final Class<T> cl,
            final float[] query, final int k) {
        return new java.util.ArrayList<>();
    }
}
