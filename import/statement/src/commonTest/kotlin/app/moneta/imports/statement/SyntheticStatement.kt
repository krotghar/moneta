package app.moneta.imports.statement

// Synthetic statement in the bank's SpreadsheetML layout. All names, numbers and amounts are invented.

internal val SYNTHETIC_ENG_SHEET = """
  <Worksheet ss:Name="Account ENG"><Table>
   <Row ss:Index="1"><Cell ss:Index="14"><Data ss:Type="String">Ivan Testov</Data></Cell></Row>
   <Row ss:Index="2"><Cell ss:Index="14"><Data ss:Type="String">1 Test Street, Testville</Data></Cell></Row>
   <Row ss:Index="4"><Cell ss:Index="14"><Data ss:Type="String">Account No: 0000000000000</Data></Cell></Row>
   <Row ss:Index="9"><Cell ss:Index="14"><Data ss:Type="String">Account currency: AMD</Data></Cell></Row>
   <Row ss:Index="10"><Cell ss:Index="5" ss:MergeDown="1"><Data ss:Type="String">Statement period:</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">01.11.2026 - 30.11.2026 ( 30 days )</Data></Cell></Row>
   <Row><Cell ss:Index="14" ss:MergeAcross="1"><Data ss:Type="String">Main card number:</Data></Cell><Cell><Data ss:Type="String">Visa 4000********1234</Data></Cell></Row>
   <Row ss:Index="14"><Cell ss:Index="1"><Data ss:Type="String">Opening balance (on 01.11.2026)</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">Inflow (total)</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">Outflow (total)</Data></Cell><Cell ss:Index="9"><Data ss:Type="String">Fees</Data></Cell><Cell ss:Index="11"><Data ss:Type="String">Penalties</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">Closing balance (on 30.11.2026)</Data></Cell></Row>
   <Row ss:Index="15"><Cell ss:Index="1"><Data ss:Type="String">+100,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-14,500.00</Data></Cell><Cell ss:Index="9"><Data ss:Type="String">0.00</Data></Cell><Cell ss:Index="11"><Data ss:Type="String">0.00</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">+135,500.00</Data></Cell></Row>
   <Row ss:Index="20"><Cell ss:Index="1"><Data ss:Type="String">Date</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">Sender/Receiver</Data></Cell></Row>
   <Row ss:Index="21"><Cell ss:Index="1"><Data ss:Type="String">05.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">1,200.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-1,200.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">06.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">*SHOP &amp; CO 12345678</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\TERMINAL 1\YEREVAN</Data></Cell></Row>
   <Row ss:Index="22"><Cell ss:Index="1"><Data ss:Type="String">10.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">7.99</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">USD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-3,100.00</Data></Cell><Cell ss:Index="8"><Data ss:Type="String">388.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">12.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">TEST COFFEE</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\CAFE\NEW YORK</Data></Cell></Row>
   <Row ss:Index="24"><Cell ss:Index="1"><Data ss:Type="String">15.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">10,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-9,900.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">15.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">BIG MARKET</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\MARKET 7\YEREVAN</Data></Cell></Row>
   <Row ss:Index="25"><Cell ss:Index="1"><Data ss:Type="String">20.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">300.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-300.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">20.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">SMS SERVICE</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\SMS</Data></Cell></Row>
   <Row ss:Index="26"><Cell ss:Index="1"><Data ss:Type="String">25.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">50,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="4"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">26.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">SALARY ACME LLC</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234</Data></Cell></Row>
   <Row ss:Index="30"><Cell ss:Index="15"><Data ss:Type="String">Closing balance</Data></Cell><Cell ss:Index="12"><Data ss:Type="String">135,500.00</Data></Cell></Row>
   <Row ss:Index="31"><Cell ss:Index="15"><Data ss:Type="String">Total</Data></Cell></Row>
   <Row ss:Index="32"><Cell ss:Index="1"><Data ss:Type="String">End of the statement</Data></Cell></Row>
  </Table></Worksheet>
"""

internal val SYNTHETIC_RUS_SHEET = """
  <Worksheet ss:Name="Account RUS"><Table>
   <Row ss:Index="1"><Cell ss:Index="14"><Data ss:Type="String">Иван Тестов</Data></Cell></Row>
   <Row ss:Index="9"><Cell ss:Index="14"><Data ss:Type="String">ACCOUNT SUMMARY ( AMD )</Data></Cell></Row>
   <Row ss:Index="10"><Cell ss:Index="5"><Data ss:Type="String">Отчетный период:</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">01.11.2026 - 30.11.2026 ( 30 дней )</Data></Cell></Row>
   <Row ss:Index="11"><Cell ss:Index="14"><Data ss:Type="String">Номер основной карты:</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">Visa 4000********1234</Data></Cell></Row>
   <Row ss:Index="14"><Cell ss:Index="1"><Data ss:Type="String">Входящий баланс (на 01.11.2026)</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">Сумма зачисленых средств</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">Сумма списанных  средств</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">Исходящий баланс (на 30.11.2026)</Data></Cell></Row>
   <Row ss:Index="15"><Cell ss:Index="1"><Data ss:Type="String">+100,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-1,200.00</Data></Cell><Cell ss:Index="16"><Data ss:Type="String">+148,800.00</Data></Cell></Row>
   <Row ss:Index="21"><Cell ss:Index="1"><Data ss:Type="String">05.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">1,200.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="6"><Data ss:Type="String">-1,200.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">06.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">*SHOP &amp; CO 12345678</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234\TERMINAL 1\YEREVAN</Data></Cell></Row>
   <Row ss:Index="22"><Cell ss:Index="1"><Data ss:Type="String">25.11.2026</Data></Cell><Cell ss:Index="2"><Data ss:Type="String">50,000.00</Data></Cell><Cell ss:Index="3"><Data ss:Type="String">AMD</Data></Cell><Cell ss:Index="4"><Data ss:Type="String">+50,000.00</Data></Cell><Cell ss:Index="10"><Data ss:Type="String">26.11.2026</Data></Cell><Cell ss:Index="14"><Data ss:Type="String">SALARY ACME LLC</Data></Cell><Cell ss:Index="15"><Data ss:Type="String">4000********1234</Data></Cell></Row>
  </Table></Worksheet>
"""

internal val SYNTHETIC_ARM_SHEET = """
  <Worksheet ss:Name="Account ARM"><Table>
   <Row ss:Index="1"><Cell ss:Index="14"><Data ss:Type="String">Test stub sheet</Data></Cell></Row>
  </Table></Worksheet>
"""

private const val WORKBOOK_HEAD = """<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">"""

private const val WORKBOOK_TAIL = "</Workbook>"

internal val SYNTHETIC_WORKBOOK = "$WORKBOOK_HEAD\n$SYNTHETIC_ARM_SHEET\n$SYNTHETIC_RUS_SHEET\n$SYNTHETIC_ENG_SHEET\n$WORKBOOK_TAIL"

internal val SYNTHETIC_RUS_ONLY_WORKBOOK = "$WORKBOOK_HEAD\n$SYNTHETIC_RUS_SHEET\n$WORKBOOK_TAIL"

internal val SYNTHETIC_BAD_AMOUNT_WORKBOOK = SYNTHETIC_WORKBOOK.replace("-1,200.00</Data></Cell><Cell ss:Index=\"10\">", "-12x00</Data></Cell><Cell ss:Index=\"10\">")

internal const val NOT_XML_TEXT = "Date;Amount\n05.11.2026;100"

internal val WORKBOOK_WITHOUT_TABLE = "$WORKBOOK_HEAD\n  <Worksheet ss:Name=\"Sheet1\"><Table><Row><Cell><Data ss:Type=\"String\">hello</Data></Cell></Row></Table></Worksheet>\n$WORKBOOK_TAIL"
