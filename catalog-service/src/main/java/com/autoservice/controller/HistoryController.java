package com.autoservice.controller;

import com.autoservice.annotation.ApiController;
import com.autoservice.audit.EntityHistory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import java.util.List;

@ApiController("/api/admin/history")
public class HistoryController {
    private final EntityHistory history;
    public HistoryController(EntityHistory history) { this.history = history; }
    @GetMapping("/{type}/{id}")
    public List<EntityHistory.Version> read(@PathVariable String type, @PathVariable long id) { return history.read(type, id); }
}
