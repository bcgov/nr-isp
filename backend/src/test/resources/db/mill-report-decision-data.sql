-- One mill and the codes its lines use, on top of mill-report-reference-data.sql. Each test adds
-- its own submissions. Invented values, not production data.

INSERT INTO THE.MILL VALUES (50, 1001, 'Alpha Sawmill', 'Z1', '00012345', '01', DATE '2020-01-01', DATE '9999-12-31', NULL, 1, 'SYSTEM', DATE '2020-01-01', 'SYSTEM', DATE '2020-01-01');
-- In effect until the middle of March 2026, so it does not own that month.
INSERT INTO THE.MILL VALUES (100, 1002, 'Beta Mills', 'Z1', '00012345', '01', DATE '2020-01-01', DATE '2026-03-15', NULL, 1, 'SYSTEM', DATE '2020-01-01', 'SYSTEM', DATE '2020-01-01');

INSERT INTO THE.LUMBER_PRODUCT_CODE VALUES ('R', DATE '2000-01-01', DATE '9999-12-31');
INSERT INTO THE.LUMBER_PRODUCT_CODE VALUES ('S', DATE '2000-01-01', DATE '9999-12-31');
-- Expired in the middle of March 2026.
INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('XP', DATE '2000-01-01', DATE '2026-03-15');

INSERT INTO THE.ISP_MILL_REPORT_MESSAGE VALUES (1, 'NEG_VOL', 'Negative volume');
INSERT INTO THE.ISP_MILL_REPORT_MESSAGE VALUES (2, 'TOT_VOL', 'Total volume does not match the lines');
