package com.autoservice.controller;

import com.autoservice.annotation.ApiController;
import com.autoservice.entity.Mechanic;
import com.autoservice.entity.Workshop;
import com.autoservice.repository.MechanicRepository;
import com.autoservice.repository.WorkshopRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@ApiController("/api/admin/directory")
public class AuditDirectoryController {
    private final WorkshopRepository workshops;
    private final MechanicRepository mechanics;
    public AuditDirectoryController(WorkshopRepository workshops, MechanicRepository mechanics) {
        this.workshops = workshops;
        this.mechanics = mechanics;
    }
    public record WorkshopRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 200) String address) { }
    public record MechanicRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 200) String specialty) { }

    @PostMapping("/workshops") @ResponseStatus(HttpStatus.CREATED)
    public Workshop createWorkshop(@Valid @RequestBody WorkshopRequest request) {
        var item = new Workshop(); item.setName(request.name()); item.setAddress(request.address());
        return workshops.saveAndFlush(item);
    }
    @PutMapping("/workshops/{id}") @Transactional
    public Workshop updateWorkshop(@PathVariable long id, @Valid @RequestBody WorkshopRequest request) {
        var item = workshops.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        item.setName(request.name()); item.setAddress(request.address()); return item;
    }
    @PostMapping("/mechanics") @ResponseStatus(HttpStatus.CREATED)
    public Mechanic createMechanic(@Valid @RequestBody MechanicRequest request) {
        var item = new Mechanic(); item.setName(request.name()); item.setSpecialty(request.specialty());
        return mechanics.saveAndFlush(item);
    }
    @PutMapping("/mechanics/{id}") @Transactional
    public Mechanic updateMechanic(@PathVariable long id, @Valid @RequestBody MechanicRequest request) {
        var item = mechanics.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        item.setName(request.name()); item.setSpecialty(request.specialty()); return item;
    }
}
