INSERT INTO menu_seed(seed_id) VALUES (0),(1);
INSERT INTO menu_item (id,shop_id,category_id,item_kind,item_name,description,image_url,price_cents,stock_qty,on_sale,flavors_json) VALUES
(7,1,1,'DISH','咖喱鸡排饭','酥脆鸡排配日式咖喱和米饭','',2000,46,TRUE,'[]'),
(8,1,1,'DISH','味噌三文鱼饭','味噌烤三文鱼配米饭和毛豆','',2400,32,TRUE,'[]'),
(9,1,1,'DISH','葱油拌面','焦香葱油和酱油拌细面','',1600,55,TRUE,'[]'),
(10,1,1,'DISH','麻婆豆腐饭','花椒豆瓣嫩豆腐配白米饭','',1800,35,TRUE,'[]'),
(11,1,2,'DISH','芝麻拌黄瓜','黄瓜拌烘香芝麻和米醋','',800,43,TRUE,'[]'),
(12,1,2,'DISH','冰镇酸梅汤','乌梅与山楂熬制的酸甜冷饮','',600,68,TRUE,'[]'),
(13,1,2,'DISH','香煎锅贴','六只鲜肉白菜锅贴配香醋','',1000,38,TRUE,'[]'),
(14,1,2,'DISH','溏心卤蛋','两枚酱油腌渍溏心蛋','',800,40,TRUE,'[]'),
(15,1,2,'DISH','芒果布丁','芒果果肉配椰奶布丁','',1200,24,TRUE,'[]'),
(16,1,3,'COMBO','鸡排咖喱套餐','香酥鸡排咖喱饭配酸梅汤','',2400,29,TRUE,'[]'),
(17,1,3,'COMBO','三文鱼套餐','烤三文鱼饭配芝麻黄瓜','',2800,18,TRUE,'[]'),
(18,1,3,'COMBO','麻婆豆腐套餐','麻婆豆腐饭搭配香煎锅贴','',2600,26,TRUE,'[]');
INSERT INTO menu_component (combo_id,item_id,quantity) VALUES
(16,7,1),(16,12,1),(17,8,1),(17,11,1),(18,10,1),(18,13,1);
UPDATE menu_item SET image_url=CONCAT('/menu/',id,'.svg') WHERE shop_id=1;
UPDATE menu_item SET description='' WHERE id=4;
