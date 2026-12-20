-- Database-per-service: one Postgres instance locally, but every service owns its own DB + user.
CREATE USER movie WITH PASSWORD 'movie';
CREATE DATABASE movie_db OWNER movie;

CREATE USER cinema WITH PASSWORD 'cinema';
CREATE DATABASE cinema_db OWNER cinema;

CREATE USER booking WITH PASSWORD 'booking';
CREATE DATABASE booking_db OWNER booking;

CREATE USER payment WITH PASSWORD 'payment';
CREATE DATABASE payment_db OWNER payment;

CREATE USER keycloak WITH PASSWORD 'keycloak';
CREATE DATABASE keycloak_db OWNER keycloak;
