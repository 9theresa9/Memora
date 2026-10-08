-- Single-instance personal archive: hold this row until commit when checking a
-- new submission key. Concurrent retries then observe the committed first save.
CREATE TABLE submission_lock (id INT PRIMARY KEY);
INSERT INTO submission_lock(id) VALUES(1);
