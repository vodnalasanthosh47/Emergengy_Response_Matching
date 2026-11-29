package com.spe.notification.models.api;

/** A stream ticket and how many seconds it stays valid for opening the stream. */
public record TicketResponse(String ticket, long expiresIn) {}
