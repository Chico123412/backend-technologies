<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
<head><meta charset="UTF-8"/><style><#include "_style.ftlh"></style></head>
<body>
<h1>Автосервіс</h1><h2>${doc.title()}</h2>
<p>Документ: ${doc.number()}<br/>Клієнт: ${doc.customer()}<br/>Дата: ${doc.date()} (${doc.zone()})</p>
<table><thead><tr><th>№</th><th>Послуга</th><th>Опис</th><th>Ціна, грн</th><th>Хвилини</th></tr></thead>
<tbody><#list doc.lines() as line><tr><td>${line.position()?c}</td><td>${line.name()}</td><td>${line.description()}</td><td class="money">${line.price()}</td><td>${line.duration()?c}</td></tr></#list></tbody></table>
<div class="totals"><p>Сума: ${doc.subtotal()} грн<br/>Знижка: ${doc.discount()} грн<br/><strong>Разом: ${doc.total()} грн</strong></p></div>
</body></html>
