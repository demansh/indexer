package com.dem.indexer.admin.web;

import com.dem.indexer.admin.model.IndexPlanPage;
import com.dem.indexer.admin.model.InvalidPageRequestException;
import com.dem.indexer.admin.service.interfaces.IndexPlanAdminService;
import com.dem.indexer.role.ConditionalOnApiRole;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@ConditionalOnApiRole
@RequestMapping("/admin/index-plan")
public class IndexPlanAdminController {

    private final IndexPlanAdminService service;

    public IndexPlanAdminController(IndexPlanAdminService service) {
        this.service = service;
    }

    @GetMapping
    public IndexPlanPage indexPlan(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        IndexPlanPage result = service.fetchPage(page, size);
        return result.hasNextPage() ? result.withNext(nextPageUrl(page, size)) : result;
    }

    private static String nextPageUrl(int page, int size) {
        return ServletUriComponentsBuilder.fromCurrentRequest()
                .replaceQueryParam("page", page + 1)
                .replaceQueryParam("size", size)
                .toUriString();
    }

    @ExceptionHandler(InvalidPageRequestException.class)
    ProblemDetail handleInvalidPageRequest(InvalidPageRequestException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getName() + " must be an integer");
    }
}
