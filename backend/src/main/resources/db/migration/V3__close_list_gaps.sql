-- Closes gaps in the order of a record's tags and a category's keywords.
--
-- Two edits of one list at the same moment used to mix and skip a position (UserLock keeps them apart
-- now). A list with a gap reads back with a null in it, and its record or category could no longer be
-- edited. Positions become 0..n-1 in their old order, by way of +1000: lists are far shorter, so no row
-- ever lands on one that hasn't moved yet.

UPDATE transaction_tags t
JOIN (
    SELECT transaction_id, position,
           ROW_NUMBER() OVER (PARTITION BY transaction_id ORDER BY position) - 1 AS place
    FROM transaction_tags
) n ON n.transaction_id = t.transaction_id AND n.position = t.position
SET t.position = n.place + 1000
WHERE n.place <> n.position;

UPDATE transaction_tags SET position = position - 1000 WHERE position >= 1000;

UPDATE category_keywords k
JOIN (
    SELECT category_id, position,
           ROW_NUMBER() OVER (PARTITION BY category_id ORDER BY position) - 1 AS place
    FROM category_keywords
) n ON n.category_id = k.category_id AND n.position = k.position
SET k.position = n.place + 1000
WHERE n.place <> n.position;

UPDATE category_keywords SET position = position - 1000 WHERE position >= 1000;
