-- 更新电影预告片为B站BV号
-- 已自动获取的BV号

UPDATE movies SET trailer_path = 'BV1jb4y1h7Ep' WHERE title = '长津湖';
UPDATE movies SET trailer_path = 'BV1dp4y1H7Z8' WHERE title = '你好，李焕英';
UPDATE movies SET trailer_path = 'BV1LJ411X7PJ' WHERE title = '唐人街探案3';
UPDATE movies SET trailer_path = 'BV1t4411M7R5' WHERE title = '哪吒之魔童降世';
UPDATE movies SET trailer_path = 'BV18s411V74M' WHERE title = '我不是药神';
UPDATE movies SET trailer_path = 'BV1ha411B72u' WHERE title = '长津湖之水门桥';

-- 以下电影需要手动在B站搜索后填入BV号
-- 搜索关键词建议：电影名 + "官方预告片"

-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '流浪地球2';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '满江红';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '流浪地球';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '独行月球';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '这个杀手不太冷静';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '万里归途';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '消失的她';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '孤注一掷';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '热辣滚烫';
-- UPDATE movies SET trailer_path = 'BV号' WHERE title = '封神第一部';
