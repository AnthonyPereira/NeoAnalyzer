package com.neosoft.neoanalyzer.web;

/** Ressource introuvable : renvoyée en HTTP 404. */
public class NotFoundException extends RuntimeException {
	public NotFoundException(String message) {
		super(message);
	}
}
