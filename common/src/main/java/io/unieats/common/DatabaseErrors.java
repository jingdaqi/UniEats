package io.unieats.common;

import java.util.Map;
import org.slf4j.*;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class DatabaseErrors {
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseErrors.class);

    @ExceptionHandler(TransientDataAccessException.class)
    public ResponseEntity<Map<String, String>> transientDatabaseFailure(TransientDataAccessException exception) {
        LOG.warn("Temporary database failure", exception);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", "数据暂时繁忙，请稍后重试"));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseFailure(DataAccessException exception) {
        LOG.error("Database operation failed", exception);
        return ResponseEntity.internalServerError().body(Map.of("message", "数据操作失败"));
    }
}
