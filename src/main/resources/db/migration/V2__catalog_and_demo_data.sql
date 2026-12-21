-- Step 12: catalog fields + demo data for a realistic customer app.
-- Demo rows use fixed ids (d0000000-...) so every database gets exactly the same demo world.

ALTER TABLE users ADD COLUMN phone text UNIQUE;

ALTER TABLE restaurants
    ADD COLUMN cuisine      text,
    ADD COLUMN area         text,
    ADD COLUMN rating       numeric(2, 1) CHECK (rating BETWEEN 0 AND 5),
    ADD COLUMN cost_for_two int CHECK (cost_for_two > 0),
    ADD COLUMN emoji        text,
    ADD COLUMN is_demo      boolean NOT NULL DEFAULT false;

ALTER TABLE menu_items
    ADD COLUMN category    text    NOT NULL DEFAULT 'Mains',
    ADD COLUMN description text,
    ADD COLUMN is_veg      boolean NOT NULL DEFAULT true,
    ADD COLUMN emoji       text,
    ADD COLUMN available   boolean NOT NULL DEFAULT true,
    ADD COLUMN sort_order  int     NOT NULL DEFAULT 0;

-- Demo riders only carry demo orders, and never the graders' orders (and the other way round).
ALTER TABLE riders ADD COLUMN is_demo boolean NOT NULL DEFAULT false;
ALTER TABLE orders ADD COLUMN is_demo boolean NOT NULL DEFAULT false;

-- ---------------------------------------------------------------- demo restaurants (Bengaluru)
INSERT INTO users (id, role, email, name, lat, lng) VALUES
 ('d0000000-0000-4000-8000-000000000001', 'RESTAURANT', 'spice-route@demo.tomato', 'Spice Route Kitchen', 12.97840, 77.64080),
 ('d0000000-0000-4000-8000-000000000002', 'RESTAURANT', 'dosa-junction@demo.tomato', 'Dosa Junction',      12.97190, 77.63850),
 ('d0000000-0000-4000-8000-000000000003', 'RESTAURANT', 'biryani-darbar@demo.tomato', 'Biryani Darbar',     12.96880, 77.64700),
 ('d0000000-0000-4000-8000-000000000004', 'RESTAURANT', 'pizza-piazza@demo.tomato', 'Pizza Piazza',         12.97560, 77.60660),
 ('d0000000-0000-4000-8000-000000000005', 'RESTAURANT', 'wok-this-way@demo.tomato', 'Wok This Way',         12.97380, 77.62150),
 ('d0000000-0000-4000-8000-000000000006', 'RESTAURANT', 'green-bowl@demo.tomato', 'The Green Bowl',         12.97960, 77.63320),
 ('d0000000-0000-4000-8000-000000000007', 'RESTAURANT', 'burger-barn@demo.tomato', 'Burger Barn',           12.96510, 77.63680),
 ('d0000000-0000-4000-8000-000000000008', 'RESTAURANT', 'sweet-tooth@demo.tomato', 'Sweet Tooth Desserts',  12.97080, 77.61290);

INSERT INTO restaurants (id, prep_minutes, cuisine, area, rating, cost_for_two, emoji, is_demo) VALUES
 ('d0000000-0000-4000-8000-000000000001', 15, 'North Indian', 'Indiranagar',  4.4, 500, '🍛', true),
 ('d0000000-0000-4000-8000-000000000002', 10, 'South Indian', 'Indiranagar',  4.6, 250, '🥞', true),
 ('d0000000-0000-4000-8000-000000000003', 20, 'Biryani',      'Domlur',       4.3, 600, '🍚', true),
 ('d0000000-0000-4000-8000-000000000004', 15, 'Italian',      'MG Road',      4.2, 700, '🍕', true),
 ('d0000000-0000-4000-8000-000000000005', 12, 'Chinese',      'Ulsoor',       4.1, 450, '🥡', true),
 ('d0000000-0000-4000-8000-000000000006',  8, 'Healthy',      'Indiranagar',  4.5, 400, '🥗', true),
 ('d0000000-0000-4000-8000-000000000007', 10, 'American',     'Domlur',       4.0, 350, '🍔', true),
 ('d0000000-0000-4000-8000-000000000008',  6, 'Desserts',     'Brigade Road', 4.7, 300, '🍨', true);

-- ---------------------------------------------------------------- demo menus
INSERT INTO menu_items (id, restaurant_id, category, name, description, price, is_veg, emoji, sort_order) VALUES
 -- Spice Route Kitchen
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Starters', 'Paneer Tikka', 'Cottage cheese cubes grilled in a clay oven', 249, true, '🧀', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Starters', 'Chicken 65', 'Spicy, crispy fried chicken bites', 269, false, '🍗', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Mains', 'Paneer Butter Masala', 'Paneer in a rich tomato and butter gravy', 279, true, '🍛', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Mains', 'Butter Chicken', 'Tandoori chicken in a creamy makhani gravy', 329, false, '🍛', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Mains', 'Dal Makhani', 'Black lentils slow cooked overnight', 219, true, '🥣', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Breads', 'Butter Naan', 'Soft leavened bread with butter', 49, true, '🫓', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Breads', 'Garlic Naan', 'Naan topped with garlic and coriander', 59, true, '🫓', 7),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000001', 'Drinks', 'Sweet Lassi', 'Chilled yoghurt drink', 89, true, '🥛', 8),
 -- Dosa Junction
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Breakfast', 'Masala Dosa', 'Crisp dosa with spiced potato filling', 129, true, '🥞', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Breakfast', 'Ghee Roast Dosa', 'Paper-thin dosa roasted in ghee', 149, true, '🥞', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Breakfast', 'Idli Vada Combo', '2 idlis and 1 medu vada with chutney and sambar', 99, true, '🍘', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Breakfast', 'Rava Idli', 'Semolina idli with cashews', 89, true, '🍘', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Mains', 'Bisi Bele Bath', 'Spicy lentil rice, Karnataka style', 139, true, '🍲', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Drinks', 'Filter Coffee', 'Strong South Indian filter coffee', 49, true, '☕', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000002', 'Desserts', 'Kesari Bath', 'Sweet semolina with saffron and ghee', 69, true, '🍮', 7),
 -- Biryani Darbar
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Biryani', 'Hyderabadi Chicken Biryani', 'Dum-cooked basmati rice with chicken', 299, false, '🍚', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Biryani', 'Mutton Biryani', 'Slow-cooked mutton with fragrant rice', 379, false, '🍚', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Biryani', 'Veg Dum Biryani', 'Mixed vegetables and saffron rice', 229, true, '🍚', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Biryani', 'Egg Biryani', 'Biryani with masala boiled eggs', 249, false, '🥚', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Sides', 'Mirchi ka Salan', 'Chilli and peanut curry', 79, true, '🌶️', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Sides', 'Raita', 'Cool yoghurt with onion and cucumber', 49, true, '🥒', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000003', 'Desserts', 'Double ka Meetha', 'Bread pudding with dry fruits', 99, true, '🍮', 7),
 -- Pizza Piazza
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Pizza', 'Margherita Pizza', 'Tomato, mozzarella and basil', 249, true, '🍕', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Pizza', 'Farmhouse Pizza', 'Capsicum, onion, mushroom and corn', 329, true, '🍕', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Pizza', 'Pepperoni Pizza', 'Chicken pepperoni and mozzarella', 399, false, '🍕', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Pasta', 'Penne Arrabbiata', 'Penne in spicy tomato sauce', 279, true, '🍝', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Pasta', 'Chicken Alfredo', 'Fettuccine in a creamy white sauce', 349, false, '🍝', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Sides', 'Garlic Bread', 'Toasted bread with garlic butter', 129, true, '🥖', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000004', 'Desserts', 'Tiramisu', 'Coffee-soaked layered dessert', 199, true, '🍰', 7),
 -- Wok This Way
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Starters', 'Veg Manchurian', 'Vegetable balls in a tangy sauce', 189, true, '🥟', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Starters', 'Chilli Chicken', 'Wok-tossed chicken with peppers', 249, false, '🌶️', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Starters', 'Veg Momos', 'Steamed dumplings, 8 pieces', 149, true, '🥟', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Mains', 'Hakka Noodles', 'Stir-fried noodles with vegetables', 179, true, '🍜', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Mains', 'Chicken Fried Rice', 'Wok-fried rice with chicken and egg', 219, false, '🍚', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Soups', 'Hot and Sour Soup', 'Spicy, tangy vegetable soup', 129, true, '🥣', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000005', 'Drinks', 'Iced Lemon Tea', 'Chilled black tea with lemon', 89, true, '🧋', 7),
 -- The Green Bowl
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Bowls', 'Quinoa Power Bowl', 'Quinoa, chickpeas, greens and tahini', 299, true, '🥗', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Bowls', 'Grilled Chicken Bowl', 'Brown rice, grilled chicken and veggies', 349, false, '🥗', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Salads', 'Greek Salad', 'Cucumber, olives, feta and tomato', 249, true, '🥗', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Wraps', 'Falafel Wrap', 'Falafel, hummus and pickled veggies', 219, true, '🌯', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Drinks', 'Green Smoothie', 'Spinach, banana and apple', 149, true, '🥤', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Drinks', 'Cold Pressed Orange', 'Fresh orange juice', 129, true, '🍊', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000006', 'Desserts', 'Chia Pudding', 'Coconut milk chia pudding with mango', 159, true, '🥭', 7),
 -- Burger Barn
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Burgers', 'Classic Veg Burger', 'Crispy veg patty, lettuce and mayo', 149, true, '🍔', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Burgers', 'Crispy Chicken Burger', 'Fried chicken fillet and slaw', 199, false, '🍔', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Burgers', 'Double Cheese Burger', 'Two patties with cheddar', 249, false, '🍔', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Sides', 'Peri Peri Fries', 'Fries tossed in peri peri spice', 109, true, '🍟', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Sides', 'Onion Rings', 'Crispy battered onion rings', 99, true, '🧅', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Drinks', 'Chocolate Shake', 'Thick chocolate milkshake', 149, true, '🥤', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000007', 'Drinks', 'Cola', 'Chilled soft drink, 300 ml', 49, true, '🥤', 7),
 -- Sweet Tooth Desserts
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Ice Cream', 'Belgian Chocolate Scoop', 'Rich dark chocolate ice cream', 129, true, '🍨', 1),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Ice Cream', 'Mango Sorbet', 'Dairy-free Alphonso mango sorbet', 119, true, '🥭', 2),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Cakes', 'Red Velvet Pastry', 'Cream cheese frosted slice', 149, true, '🍰', 3),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Cakes', 'Chocolate Truffle Pastry', 'Layers of chocolate ganache', 139, true, '🍫', 4),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Indian Sweets', 'Gulab Jamun (2 pcs)', 'Warm milk dumplings in syrup', 79, true, '🍡', 5),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Indian Sweets', 'Rasmalai (2 pcs)', 'Soft paneer discs in saffron milk', 119, true, '🍮', 6),
 (gen_random_uuid(), 'd0000000-0000-4000-8000-000000000008', 'Shakes', 'Brownie Shake', 'Shake blended with a fudge brownie', 179, true, '🥤', 7);

-- ---------------------------------------------------------------- demo riders (offline until demo mode moves them)
INSERT INTO users (id, role, name, lat, lng) VALUES
 ('d0000000-0000-4000-8000-000000000101', 'RIDER', 'Ravi Kumar',     12.9755, 77.6380),
 ('d0000000-0000-4000-8000-000000000102', 'RIDER', 'Imran Pasha',    12.9720, 77.6420),
 ('d0000000-0000-4000-8000-000000000103', 'RIDER', 'Suresh Gowda',   12.9690, 77.6350),
 ('d0000000-0000-4000-8000-000000000104', 'RIDER', 'Arjun Nair',     12.9770, 77.6300),
 ('d0000000-0000-4000-8000-000000000105', 'RIDER', 'Manjunath R',    12.9740, 77.6150),
 ('d0000000-0000-4000-8000-000000000106', 'RIDER', 'Priya Shetty',   12.9760, 77.6080),
 ('d0000000-0000-4000-8000-000000000107', 'RIDER', 'Kiran Rao',      12.9705, 77.6200),
 ('d0000000-0000-4000-8000-000000000108', 'RIDER', 'Venkatesh M',    12.9665, 77.6400),
 ('d0000000-0000-4000-8000-000000000109', 'RIDER', 'Farhan Ali',     12.9800, 77.6370),
 ('d0000000-0000-4000-8000-000000000110', 'RIDER', 'Deepa Joshi',    12.9730, 77.6250),
 ('d0000000-0000-4000-8000-000000000111', 'RIDER', 'Naveen Reddy',   12.9680, 77.6460),
 ('d0000000-0000-4000-8000-000000000112', 'RIDER', 'Lokesh B',       12.9785, 77.6180),
 ('d0000000-0000-4000-8000-000000000113', 'RIDER', 'Sameer Khan',    12.9710, 77.6110),
 ('d0000000-0000-4000-8000-000000000114', 'RIDER', 'Anitha S',       12.9745, 77.6440),
 ('d0000000-0000-4000-8000-000000000115', 'RIDER', 'Rahul Verma',    12.9695, 77.6290);

INSERT INTO riders (id, capacity, load, is_demo)
SELECT id, 2, 0, true FROM users WHERE id::text LIKE 'd0000000-0000-4000-8000-0000000001%' AND role = 'RIDER';
