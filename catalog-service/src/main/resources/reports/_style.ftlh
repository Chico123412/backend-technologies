@page { size: A4; margin: 18mm 14mm 20mm;
  @bottom-center { content: "Сторінка " counter(page) " з " counter(pages); font-family: 'DejaVu Sans'; font-size: 9pt; }
}
body { font-family: 'DejaVu Sans'; font-size: 10pt; color: #202938; }
h1 { font-size: 22pt; color: #234a68; }
h2 { font-size: 15pt; }
table { width: 100%; border-collapse: collapse; -fs-table-paginate: paginate; }
thead { display: table-header-group; }
th { background-color: #e8eef3; }
th, td { border: 1px solid #bcc7cf; padding: 6px; }
tr { page-break-inside: avoid; }
.money { text-align: right; white-space: nowrap; }
.totals { text-align: right; page-break-inside: avoid; margin-top: 12px; }
