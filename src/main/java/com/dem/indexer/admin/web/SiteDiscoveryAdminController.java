package com.dem.indexer.admin.web;

import com.dem.indexer.admin.model.SiteDiscoveryDetails;
import com.dem.indexer.admin.model.SiteNotFoundException;
import com.dem.indexer.admin.service.interfaces.SiteDiscoveryAdminService;
import com.dem.indexer.role.ConditionalOnApiRole;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@ConditionalOnApiRole
@RequestMapping("/admin/index-plan/{id}/discovery")
public class SiteDiscoveryAdminController {

    private final SiteDiscoveryAdminService service;

    public SiteDiscoveryAdminController(SiteDiscoveryAdminService service) {
        this.service = service;
    }

    @GetMapping
    public SiteDiscoveryDetails discovery(@PathVariable long id) {
        return service.fetch(id);
    }

    @ExceptionHandler(SiteNotFoundException.class)
    ProblemDetail handleNotFound(SiteNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getName() + " must be an integer");
    }
}
