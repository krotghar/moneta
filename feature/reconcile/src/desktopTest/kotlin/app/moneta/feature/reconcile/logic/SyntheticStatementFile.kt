package app.moneta.feature.reconcile.logic

// A synthetic statement in the layout of the bank's SpreadsheetML file. Every name, number and amount is invented.

private const val STATEMENT_SHEET = """
  <Worksheet ss:Name="Account ENG"><Table>
   <Row ss:Index="9"><Cell ss:Index="14"><Data ss:Type="String">Account currency: AMD</Data></Cell></Row>
   <Row ss:Index="11"><Cell ss:Index="14" ss:MergeAcross="1"><Data ss:Type="String">Main card number:</Data></Cell><Cell><Data ss:Type="String">Visa 4000********1234</Data></Cell></Row>
   <Row ss:Index="14"><Cell ss:Index="1"><Data ss:Type="String">Opening balance (on 01.11.2026)</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">Inflow (total)</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">Outflow (total)</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">Closing balance (on 30.11.2026)</Data></Cell></Row>
   <Row ss:Index="15"><Cell ss:Index="1"><Data ss:Type="String">+100,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-14,200.00</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">+135,800.00</Data></Cell></Row>
   <Row ss:Index="21"><Cell ss:Index="1"><Data ss:Type="String">05.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">1,200.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-1,200.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">06.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">*SHOP 12345678</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\TERMINAL 1\YEREVAN</Data></Cell></Row>
   <Row ss:Index="22"><Cell ss:Index="1"><Data ss:Type="String">10.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">7.99</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">USD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-3,100.00</Data></Cell><Cell ss:Index="8"><Data ss:Type="String">388.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">12.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">TEST COFFEE</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\CAFE\NEW YORK</Data></Cell></Row>
   <Row ss:Index="23"><Cell ss:Index="1"><Data ss:Type="String">15.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">9,900.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-9,900.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">15.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">BIG MARKET</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\MARKET 7\YEREVAN</Data></Cell></Row>
   <Row ss:Index="24"><Cell ss:Index="1"><Data ss:Type="String">25.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">50,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="4"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">26.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">SALARY ACME LLC</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234</Data></Cell></Row>
   <Row ss:Index="30"><Cell ss:Index="15"><Data ss:Type="String">Closing balance</Data></Cell><Cell ss:Index="12"><Data ss:Type="String">135,800.00</Data></Cell></Row>
  </Table></Worksheet>
"""

/** Rows by index: 0 shop, 1 coffee in USD, 2 market, 3 salary. */
internal const val SYNTHETIC_STATEMENT_FILE = """<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
$STATEMENT_SHEET
</Workbook>"""

internal val SYNTHETIC_STATEMENT_FILE_USD: String = SYNTHETIC_STATEMENT_FILE.replace("Account currency: AMD", "Account currency: USD")

internal const val NOT_A_STATEMENT = "Date;Amount\n05.11.2026;100"
