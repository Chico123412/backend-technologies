package com.autoservice.batch;

import com.autoservice.entity.ServiceItem;

public record ImportItem(int line, ServiceItem entity) { }
