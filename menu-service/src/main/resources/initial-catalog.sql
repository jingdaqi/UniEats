INSERT INTO menu_shop (id, shop_name) VALUES (1,'一食堂 · 风味小厨'), (2,'二食堂 · 轻食工坊');
INSERT INTO menu_category (id,shop_id,category_name,sort_order,enabled) VALUES
(1,1,'招牌饭食',10,TRUE),(2,1,'饮品小食',20,TRUE),(3,1,'搭配套餐',30,TRUE),
(4,2,'轻食沙拉',10,TRUE),(5,2,'现制饮品',20,TRUE);
INSERT INTO menu_item (id,shop_id,category_id,item_kind,item_name,description,image_url,price_cents,stock_qty,on_sale,flavors_json) VALUES
(1,1,1,'DISH','照烧鸡腿饭','照烧去骨鸡腿配时蔬米饭','',1800,40,TRUE,'[]'),
(2,1,1,'DISH','番茄牛肉面','慢炖番茄牛肉汤与手工面','',2200,30,TRUE,'[{"name":"辣度","options":["不辣","微辣","中辣"]}]'),
(3,1,2,'DISH','茉莉冷泡茶','冷萃茉莉绿茶','',600,60,TRUE,'[]'),
(4,1,3,'COMBO','鸡腿饭双享套餐','一份照烧鸡腿饭搭配一杯茉莉冷泡茶','',2200,25,TRUE,'[]'),
(5,2,4,'DISH','炙烤鸡肉沙拉','鸡胸肉、时令蔬菜与油醋汁','',2000,25,TRUE,'[]'),
(6,2,5,'DISH','鲜榨香橙汁','现榨甜橙','',1000,30,TRUE,'[]');
INSERT INTO menu_component (combo_id,item_id,quantity) VALUES (4,1,1),(4,3,1);
