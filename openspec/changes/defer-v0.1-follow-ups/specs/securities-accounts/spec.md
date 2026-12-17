## ADDED Requirements

### Requirement: Position details

The app SHALL show the details of a position on demand. The details are the ISIN, the security number, the market, the date and time of the last quote under "Trade date", the currency of the quote, the market value, the purchase price, and the purchase date when it is known.

#### Scenario: Open details

- **GIVEN** a position with the ISIN DE0001234567, the security number 123456, the market "Xetra", and a quote from 6 November 2026 at 17:35
- **WHEN** the user opens the details of the position
- **THEN** the details show the ISIN DE0001234567, the security number 123456, "Market" with "Xetra", and "Trade date" with 06.11.2026 17:35

#### Scenario: Missing fields

- **GIVEN** an extension returns a position with a name and a value and no ISIN
- **WHEN** the user opens the details of the position
- **THEN** the details leave the ISIN empty and show no error
