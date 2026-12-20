-- Fixed IDs 1..10 so cinema-service's ShowtimeSeeder stays consistent without runtime coupling.
INSERT INTO movie (id, title, description, duration_minutes, director, release_date, poster_url, trailer_url, rating, age_rating, status) VALUES
(1, 'Mai',
 'Câu chuyện tình cảm sâu lắng về Mai, một nữ nhân viên massage gần 40 tuổi mang nhiều tổn thương quá khứ, vô tình gặp Dương — chàng nhạc công trẻ phóng khoáng tại khu chung cư cũ ở Sài Gòn.',
 131, 'Trấn Thành', '2024-02-10', 'https://picsum.photos/seed/movie1/400/600', 'https://www.youtube.com/watch?v=mai-trailer', 8.6, 'T18', 'NOW_SHOWING'),

(2, 'Đào, Phở và Piano',
 'Lấy bối cảnh trận chiến 60 ngày đêm bảo vệ Hà Nội cuối năm 1946, bộ phim khắc họa tình yêu đôi lứa và khí phách hào hoa của những người dân Thủ đô giữa khói lửa chiến tranh.',
 100, 'Phi Tiến Sơn', '2024-02-10', 'https://picsum.photos/seed/movie2/400/600', 'https://www.youtube.com/watch?v=dao-pho-piano', 8.4, 'T13', 'NOW_SHOWING'),

(3, 'Lật Mặt 7: Một Điều Ước',
 'Bà Hai ở tuổi 73 sống một mình tại vùng quê hẻo lánh. Khi biến cố bất ngờ ập đến, năm người con trưởng thành ở khắp nơi phải đối diện với câu hỏi về chữ hiếu và tình thân gia đình.',
 138, 'Lý Hải', '2024-04-26', 'https://picsum.photos/seed/movie3/400/600', 'https://www.youtube.com/watch?v=lat-mat-7', 8.5, 'K', 'NOW_SHOWING'),

(4, 'Dune: Hành Tinh Cát - Phần Hai',
 'Paul Atreides hợp lực cùng Chani và tộc người Fremen trên hành trình báo thù những kẻ đã hủy diệt gia tộc mình, đồng thời đứng trước lựa chọn giữa tình yêu và vận mệnh vũ trụ.',
 166, 'Denis Villeneuve', '2024-03-01', 'https://picsum.photos/seed/movie4/400/600', 'https://www.youtube.com/watch?v=dune-part-two', 8.8, 'T16', 'NOW_SHOWING'),

(5, 'Exhuma: Quật Mộ Trùng Ma',
 'Hai pháp sư trẻ cùng thầy phong thủy và chuyên gia tang lễ nhận lời khai quật ngôi mộ cổ bí ẩn của một gia tộc giàu có, vô tình giải phóng thế lực tâm linh kinh hoàng.',
 134, 'Jang Jae-hyun', '2024-03-15', 'https://picsum.photos/seed/movie5/400/600', 'https://www.youtube.com/watch?v=exhuma-trailer', 8.2, 'T16', 'NOW_SHOWING'),

(6, 'Kung Fu Panda 4',
 'Thần Long Đại Hiệp Po được giao trọng trách trở thành Thủ lĩnh Tinh thần của Thung lũng Bình Yên và phải tìm người kế nhiệm trước khi đối đầu với nữ phù thủy tắc kè hoa Chameleon.',
 94, 'Mike Mitchell', '2024-03-08', 'https://picsum.photos/seed/movie6/400/600', 'https://www.youtube.com/watch?v=kung-fu-panda-4', 7.6, 'P', 'NOW_SHOWING'),

(7, 'Godzilla x Kong: Đế Chế Mới',
 'Hai quái thú huyền thoại Godzilla và Kong buộc phải tạm gác mâu thuẫn để hợp sức chống lại mối đe dọa khổng lồ chưa từng xuất hiện ẩn sâu dưới lòng Trái Đất Rỗng.',
 115, 'Adam Wingard', '2024-03-29', 'https://picsum.photos/seed/movie7/400/600', 'https://www.youtube.com/watch?v=godzilla-x-kong', 7.4, 'K', 'NOW_SHOWING'),

(8, 'Mưa Trên Cánh Bướm',
 'Một người phụ nữ trung niên ở Hà Nội phát hiện chồng ngoại tình qua bản tin truyền hình và quyết định tìm đến thầy bùa trực tuyến để níu kéo hạnh phúc gia đình, mở ra chuỗi tình huống siêu thực.',
 97, 'Dương Diệu Linh', '2025-01-03', 'https://picsum.photos/seed/movie8/400/600', 'https://www.youtube.com/watch?v=mua-tren-canh-buom', 8.0, 'T16', 'COMING_SOON'),

(9, 'Deadpool & Wolverine',
 'Wade Wilson rời bỏ cuộc sống bình lặng khi tổ chức TVA kéo anh vào một nhiệm vụ đa vũ trụ đầy hỗn loạn cùng chiến hữu bất đắc dĩ Wolverine.',
 128, 'Shawn Levy', '2025-02-14', 'https://picsum.photos/seed/movie9/400/600', 'https://www.youtube.com/watch?v=deadpool-wolverine', 8.3, 'T18', 'COMING_SOON'),

(10, 'Inside Out 2: Những Mảnh Ghép Cảm Xúc 2',
 'Bước vào tuổi thiếu niên, trụ sở cảm xúc trong tâm trí Riley đón thêm những vị khách mới đầy bất ngờ như Lo Âu, Ganh Tị, Xấu Hổ và Chán Nản.',
 96, 'Kelsey Mann', '2025-03-01', 'https://picsum.photos/seed/movie10/400/600', 'https://www.youtube.com/watch?v=inside-out-2', 8.5, 'P', 'COMING_SOON');

INSERT INTO movie_genre (movie_id, genre) VALUES
(1, 'Drama'), (1, 'Romance'),
(2, 'History'), (2, 'Drama'), (2, 'War'),
(3, 'Family'), (3, 'Drama'),
(4, 'Sci-Fi'), (4, 'Adventure'), (4, 'Action'),
(5, 'Horror'), (5, 'Mystery'), (5, 'Thriller'),
(6, 'Animation'), (6, 'Action'), (6, 'Comedy'),
(7, 'Action'), (7, 'Sci-Fi'), (7, 'Adventure'),
(8, 'Drama'), (8, 'Comedy'), (8, 'Fantasy'),
(9, 'Action'), (9, 'Comedy'), (9, 'Sci-Fi'),
(10, 'Animation'), (10, 'Family'), (10, 'Comedy');

INSERT INTO movie_cast (movie_id, cast_order, actor_name) VALUES
(1, 0, 'Phương Anh Đào'), (1, 1, 'Tuấn Trần'), (1, 2, 'Trấn Thành'), (1, 3, 'Hồng Đào'),
(2, 0, 'Doãn Quốc Đam'), (2, 1, 'Cao Thị Thùy Linh'), (2, 2, 'NSND Trung Hiếu'),
(3, 0, 'NSƯT Thanh Hiền'), (3, 1, 'Trương Minh Cường'), (3, 2, 'Đinh Y Nhung'), (3, 3, 'Quách Ngọc Tuyên'),
(4, 0, 'Timothée Chalamet'), (4, 1, 'Zendaya'), (4, 2, 'Rebecca Ferguson'), (4, 3, 'Javier Bardem'),
(5, 0, 'Choi Min-sik'), (5, 1, 'Kim Go-eun'), (5, 2, 'Yoo Hae-jin'), (5, 3, 'Lee Do-hyun'),
(6, 0, 'Jack Black'), (6, 1, 'Awkwafina'), (6, 2, 'Viola Davis'),
(7, 0, 'Rebecca Hall'), (7, 1, 'Brian Tyree Henry'), (7, 2, 'Dan Stevens'),
(8, 0, 'Tú Oanh'), (8, 1, 'Nguyễn Nam Linh'), (8, 2, 'Lê Vũ Long'),
(9, 0, 'Ryan Reynolds'), (9, 1, 'Hugh Jackman'), (9, 2, 'Emma Corrin'),
(10, 0, 'Amy Poehler'), (10, 1, 'Maya Hawke'), (10, 2, 'Kensington Tallman');

SELECT setval(pg_get_serial_sequence('movie', 'id'), (SELECT COALESCE(MAX(id), 1) FROM movie), true);
