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

package io.github.xdstorage.properties;

import io.github.xdstorage.annotations.XdStorageObjectId;
import io.github.xdstorage.annotations.XdStorageObjectPolicy;
import io.github.xdstorage.XdStoragePolicy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PROPTEST: the StoreAsClassObjects + HASH id-index arm of the shared shape.
 */
@XdStorageObjectPolicy(policy = XdStoragePolicy.StoreAsClassObjects)
public class PropWide implements PropWideLike {

    @XdStorageObjectId
    private String id;

    private String name;
    private Long amount;
    private Integer count;
    private Double ratio;
    private Boolean active;
    private Date created;
    private BigDecimal decimal;
    private List<String> tags = new ArrayList<>();
    private Map<String, String> meta = new HashMap<>();
    private String[] labels = new String[0];
    private PropNested nested;

    /** UUID — stored as its canonical ISO-8601 string. */
    private UUID uuid;

    /** Instant — stored as ISO-8601. */
    private Instant instant;

    /** LocalDate — stored as ISO-8601. */
    private LocalDate localDate;

    /** LocalDateTime — stored as ISO-8601. */
    private LocalDateTime localDateTime;

    /** Duration — stored as ISO-8601 (ISO-8601 duration format, e.g. "PT1H30M"). */
    private Duration duration;

    @Override
    public String getId() {
        return id;
    }

    @Override
    public void setId(String id) {
        this.id = id;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void setName(String name) {
        this.name = name;
    }

    @Override
    public Long getAmount() {
        return amount;
    }

    @Override
    public void setAmount(Long amount) {
        this.amount = amount;
    }

    @Override
    public Integer getCount() {
        return count;
    }

    @Override
    public void setCount(Integer count) {
        this.count = count;
    }

    @Override
    public Double getRatio() {
        return ratio;
    }

    @Override
    public void setRatio(Double ratio) {
        this.ratio = ratio;
    }

    @Override
    public Boolean getActive() {
        return active;
    }

    @Override
    public void setActive(Boolean active) {
        this.active = active;
    }

    @Override
    public Date getCreated() {
        return created;
    }

    @Override
    public void setCreated(Date created) {
        this.created = created;
    }

    @Override
    public BigDecimal getDecimal() {
        return decimal;
    }

    @Override
    public void setDecimal(BigDecimal decimal) {
        this.decimal = decimal;
    }

    @Override
    public List<String> getTags() {
        return tags;
    }

    @Override
    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    @Override
    public Map<String, String> getMeta() {
        return meta;
    }

    @Override
    public void setMeta(Map<String, String> meta) {
        this.meta = meta;
    }

    @Override
    public String[] getLabels() {
        return labels;
    }

    @Override
    public void setLabels(String[] labels) {
        this.labels = labels;
    }

    @Override
    public PropNested getNested() {
        return nested;
    }

    @Override
    public void setNested(PropNested nested) {
        this.nested = nested;
    }

    @Override
    public UUID getUuid() { return uuid; }
    @Override public void setUuid(UUID uuid) { this.uuid = uuid; }

    @Override
    public Instant getInstant() { return instant; }
    @Override public void setInstant(Instant instant) { this.instant = instant; }

    @Override
    public LocalDate getLocalDate() { return localDate; }
    @Override public void setLocalDate(LocalDate localDate) { this.localDate = localDate; }

    @Override
    public LocalDateTime getLocalDateTime() { return localDateTime; }
    @Override public void setLocalDateTime(LocalDateTime localDateTime) { this.localDateTime = localDateTime; }

    @Override
    public Duration getDuration() { return duration; }
    @Override public void setDuration(Duration duration) { this.duration = duration; }
}
