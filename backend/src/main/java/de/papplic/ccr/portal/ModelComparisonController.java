package de.papplic.ccr.portal;

import de.papplic.ccr.models.ModelComparison;
import de.papplic.ccr.models.ModelComparisonService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/models")
public class ModelComparisonController {

    private final ModelComparisonService modelComparisonService;

    public ModelComparisonController(ModelComparisonService modelComparisonService) {
        this.modelComparisonService = modelComparisonService;
    }

    @PostMapping("/comparisons")
    public ModelComparison record(@RequestBody ModelComparisonRequest request) {
        if (request == null || request.qualityScore() == null || request.costEur() == null) {
            throw new IllegalArgumentException("qualityScore and costEur are required");
        }
        return modelComparisonService.record(
                request.modelId(),
                request.modelVersion(),
                request.dataClassification(),
                request.datasetVersion(),
                request.skillHash(),
                request.qualityScore(),
                request.costEur());
    }

    @GetMapping("/comparisons")
    public List<ModelComparison> list() {
        return modelComparisonService.list();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.TEXT_PLAIN)
                .body(exception.getMessage());
    }
}
