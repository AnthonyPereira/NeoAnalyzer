package com.neosoft.neoanalyzer.common;

import java.util.Map;

import com.neosoft.neoanalyzer.llm.LlmException;
import com.neosoft.neoanalyzer.llm.TokenBudgetExceededException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Toutes les erreurs de l'API sont renvoyées sous la forme {"error": "message"}. */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(NotFoundException.class)
	public ResponseEntity<Map<String, String>> notFound(NotFoundException e) {
		return body(HttpStatus.NOT_FOUND, e.getMessage());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<Map<String, String>> invalidBody(MethodArgumentNotValidException e) {
		String detail = e.getBindingResult().getFieldErrors().stream().findFirst()
				.map(f -> f.getField() + " : " + f.getDefaultMessage()).orElse("données invalides");
		return body(HttpStatus.BAD_REQUEST, "Requête invalide : " + detail);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<Map<String, String>> constraint(ConstraintViolationException e) {
		return body(HttpStatus.BAD_REQUEST, "Requête invalide : " + e.getMessage());
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Map<String, String>> unreadable(HttpMessageNotReadableException e) {
		return body(HttpStatus.BAD_REQUEST, "Requête invalide : corps JSON illisible");
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<Map<String, String>> typeMismatch(MethodArgumentTypeMismatchException e) {
		return body(HttpStatus.BAD_REQUEST, "Requête invalide : paramètre '" + e.getName() + "' invalide");
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<Map<String, String>> illegalArgument(IllegalArgumentException e) {
		return body(HttpStatus.BAD_REQUEST, e.getMessage());
	}

	@ExceptionHandler(TokenBudgetExceededException.class)
	public ResponseEntity<Map<String, String>> budget(TokenBudgetExceededException e) {
		log.warn("Budget de tokens dépassé : {}", e.getMessage());
		return body(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
	}

	@ExceptionHandler(LlmException.class)
	public ResponseEntity<Map<String, String>> llm(LlmException e) {
		log.warn("Erreur du modèle : {}", e.getMessage());
		return body(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Map<String, String>> other(Exception e) {
		if (e instanceof ErrorResponse er) {
			HttpStatusCode status = er.getStatusCode();
			return ResponseEntity.status(status).body(Map.of("error",
					status.value() == 404 ? "Ressource introuvable" : "Requête non supportée"));
		}
		log.error("Erreur interne", e);
		return body(HttpStatus.INTERNAL_SERVER_ERROR, "Erreur interne du serveur");
	}

	private static ResponseEntity<Map<String, String>> body(HttpStatus status, String message) {
		return ResponseEntity.status(status).body(Map.of("error", message == null ? "Erreur" : message));
	}
}
