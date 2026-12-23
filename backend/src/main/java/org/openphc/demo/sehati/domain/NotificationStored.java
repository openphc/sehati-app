package org.openphc.demo.sehati.domain;

import java.util.UUID;

/** Published inside the delivery transaction; the push sender acts on it only after the commit. */
public record NotificationStored(UUID notificationId) {
}
