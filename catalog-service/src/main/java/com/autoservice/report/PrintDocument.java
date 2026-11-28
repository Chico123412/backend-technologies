package com.autoservice.report;

import java.util.List;

public record PrintDocument(String title, String number, String customer, String date, String zone,
                            List<Line> lines, String subtotal, String discount, String total) {
    public record Line(int position, String name, String description, String price, int duration) { }
}
