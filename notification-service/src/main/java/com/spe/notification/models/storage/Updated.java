package com.spe.notification.models.storage;

/** The result of an update: the record as it is now, and whether this call changed it. */
public record Updated<T>(Stored<T> doc, boolean changed) {}
