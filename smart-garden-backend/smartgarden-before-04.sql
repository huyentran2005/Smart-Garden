--
-- PostgreSQL database dump
--

\restrict cEDEwtwI30u2MINAPjUe7GKlfTxYWIfQirpUMKLDCQoP2H7I2Is0pTE2KRtwGf4

-- Dumped from database version 16.15
-- Dumped by pg_dump version 16.15

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: notification; Type: TABLE; Schema: public; Owner: smartgarden
--

CREATE TABLE public.notification (
    id bigint NOT NULL,
    type character varying(30) NOT NULL,
    message character varying(255) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    read_at timestamp with time zone
);


ALTER TABLE public.notification OWNER TO smartgarden;

--
-- Name: notification_id_seq; Type: SEQUENCE; Schema: public; Owner: smartgarden
--

CREATE SEQUENCE public.notification_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.notification_id_seq OWNER TO smartgarden;

--
-- Name: notification_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: smartgarden
--

ALTER SEQUENCE public.notification_id_seq OWNED BY public.notification.id;


--
-- Name: sensor_reading; Type: TABLE; Schema: public; Owner: smartgarden
--

CREATE TABLE public.sensor_reading (
    entry_id bigint NOT NULL,
    recorded_at timestamp with time zone NOT NULL,
    temp double precision,
    air_humidity double precision,
    soil double precision,
    light double precision,
    pump_status smallint,
    water_status smallint
);


ALTER TABLE public.sensor_reading OWNER TO smartgarden;

--
-- Name: watering_log; Type: TABLE; Schema: public; Owner: smartgarden
--

CREATE TABLE public.watering_log (
    id bigint NOT NULL,
    source character varying(20) NOT NULL,
    schedule_id bigint,
    status character varying(20) NOT NULL,
    requested_duration_seconds integer,
    started_at timestamp with time zone NOT NULL,
    ended_at timestamp with time zone,
    actual_duration_seconds integer,
    stop_reason character varying(30),
    restore_mode character varying(20),
    message character varying(255)
);


ALTER TABLE public.watering_log OWNER TO smartgarden;

--
-- Name: watering_log_id_seq; Type: SEQUENCE; Schema: public; Owner: smartgarden
--

CREATE SEQUENCE public.watering_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.watering_log_id_seq OWNER TO smartgarden;

--
-- Name: watering_log_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: smartgarden
--

ALTER SEQUENCE public.watering_log_id_seq OWNED BY public.watering_log.id;


--
-- Name: watering_schedule; Type: TABLE; Schema: public; Owner: smartgarden
--

CREATE TABLE public.watering_schedule (
    id bigint NOT NULL,
    day_of_week integer NOT NULL,
    start_time time without time zone NOT NULL,
    duration_seconds integer NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    last_triggered_on date,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT watering_schedule_day_of_week_check CHECK (((day_of_week >= 1) AND (day_of_week <= 7))),
    CONSTRAINT watering_schedule_duration_seconds_check CHECK ((duration_seconds > 0))
);


ALTER TABLE public.watering_schedule OWNER TO smartgarden;

--
-- Name: watering_schedule_id_seq; Type: SEQUENCE; Schema: public; Owner: smartgarden
--

CREATE SEQUENCE public.watering_schedule_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.watering_schedule_id_seq OWNER TO smartgarden;

--
-- Name: watering_schedule_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: smartgarden
--

ALTER SEQUENCE public.watering_schedule_id_seq OWNED BY public.watering_schedule.id;


--
-- Name: watering_schedule_skip; Type: TABLE; Schema: public; Owner: smartgarden
--

CREATE TABLE public.watering_schedule_skip (
    id bigint NOT NULL,
    schedule_id bigint NOT NULL,
    skip_date date NOT NULL
);


ALTER TABLE public.watering_schedule_skip OWNER TO smartgarden;

--
-- Name: watering_schedule_skip_id_seq; Type: SEQUENCE; Schema: public; Owner: smartgarden
--

CREATE SEQUENCE public.watering_schedule_skip_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.watering_schedule_skip_id_seq OWNER TO smartgarden;

--
-- Name: watering_schedule_skip_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: smartgarden
--

ALTER SEQUENCE public.watering_schedule_skip_id_seq OWNED BY public.watering_schedule_skip.id;


--
-- Name: notification id; Type: DEFAULT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.notification ALTER COLUMN id SET DEFAULT nextval('public.notification_id_seq'::regclass);


--
-- Name: watering_log id; Type: DEFAULT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_log ALTER COLUMN id SET DEFAULT nextval('public.watering_log_id_seq'::regclass);


--
-- Name: watering_schedule id; Type: DEFAULT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule ALTER COLUMN id SET DEFAULT nextval('public.watering_schedule_id_seq'::regclass);


--
-- Name: watering_schedule_skip id; Type: DEFAULT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule_skip ALTER COLUMN id SET DEFAULT nextval('public.watering_schedule_skip_id_seq'::regclass);


--
-- Data for Name: notification; Type: TABLE DATA; Schema: public; Owner: smartgarden
--

COPY public.notification (id, type, message, created_at, read_at) FROM stdin;
\.


--
-- Data for Name: sensor_reading; Type: TABLE DATA; Schema: public; Owner: smartgarden
--

COPY public.sensor_reading (entry_id, recorded_at, temp, air_humidity, soil, light, pump_status, water_status) FROM stdin;
1	2026-10-31 16:45:25+00	0.4	128	14.94	115	1	1
2	2026-10-31 16:45:45+00	31.2	33	0	200.83	0	1
3	2026-10-31 16:46:05+00	31.3	33	0	150.83	0	1
4	2026-10-31 16:46:25+00	31.6	33	0	0.83	0	1
5	2026-10-31 16:46:45+00	31.3	33	0	0.83	0	1
6	2026-11-20 08:15:00+00	26.5	74.2	54.5	1015	0	1
7	2026-11-20 08:30:00+00	26.4	73.7	53	1040	0	1
8	2026-11-20 08:45:00+00	26.9	73.2	51.5	1200	0	1
9	2026-11-20 09:00:00+00	27.5	71.2	50	1360	0	1
10	2026-11-20 09:15:00+00	27.4	70.8	48.5	1385	0	1
11	2026-11-20 09:30:00+00	27.9	70.3	47	1545	0	1
12	2026-11-20 09:45:00+00	28.4	69.9	45.5	1705	1	1
13	2026-11-20 10:00:00+00	28.3	67.8	49	1730	1	1
14	2026-11-20 10:15:00+00	28.9	67.4	47.5	1890	0	1
15	2026-11-20 10:30:00+00	29.4	66.9	46	2050	0	1
16	2026-11-20 10:45:00+00	29.3	66.5	44.5	2075	0	1
17	2026-11-20 11:00:00+00	29.8	64.4	43	2235	1	1
18	2026-11-20 11:15:00+00	30.3	63.9	45.5	2395	1	1
19	2026-11-20 11:30:00+00	30.3	63.5	44	2420	0	0
20	2026-11-20 11:45:00+00	30.8	63.1	42.5	2580	0	0
\.


--
-- Data for Name: watering_log; Type: TABLE DATA; Schema: public; Owner: smartgarden
--

COPY public.watering_log (id, source, schedule_id, status, requested_duration_seconds, started_at, ended_at, actual_duration_seconds, stop_reason, restore_mode, message) FROM stdin;
\.


--
-- Data for Name: watering_schedule; Type: TABLE DATA; Schema: public; Owner: smartgarden
--

COPY public.watering_schedule (id, day_of_week, start_time, duration_seconds, enabled, last_triggered_on, created_at, updated_at) FROM stdin;
1	3	22:00:00	60	t	\N	2026-11-25 19:05:11.59805+00	2026-11-25 19:05:11.59805+00
2	3	22:30:00	90	t	\N	2026-11-25 19:05:11.59805+00	2026-11-25 19:08:42.698691+00
\.


--
-- Data for Name: watering_schedule_skip; Type: TABLE DATA; Schema: public; Owner: smartgarden
--

COPY public.watering_schedule_skip (id, schedule_id, skip_date) FROM stdin;
\.


--
-- Name: notification_id_seq; Type: SEQUENCE SET; Schema: public; Owner: smartgarden
--

SELECT pg_catalog.setval('public.notification_id_seq', 1, false);


--
-- Name: watering_log_id_seq; Type: SEQUENCE SET; Schema: public; Owner: smartgarden
--

SELECT pg_catalog.setval('public.watering_log_id_seq', 1, false);


--
-- Name: watering_schedule_id_seq; Type: SEQUENCE SET; Schema: public; Owner: smartgarden
--

SELECT pg_catalog.setval('public.watering_schedule_id_seq', 2, true);


--
-- Name: watering_schedule_skip_id_seq; Type: SEQUENCE SET; Schema: public; Owner: smartgarden
--

SELECT pg_catalog.setval('public.watering_schedule_skip_id_seq', 1, false);


--
-- Name: notification notification_pkey; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.notification
    ADD CONSTRAINT notification_pkey PRIMARY KEY (id);


--
-- Name: sensor_reading sensor_reading_pkey; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.sensor_reading
    ADD CONSTRAINT sensor_reading_pkey PRIMARY KEY (entry_id);


--
-- Name: watering_schedule_skip uq_watering_schedule_skip; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule_skip
    ADD CONSTRAINT uq_watering_schedule_skip UNIQUE (schedule_id, skip_date);


--
-- Name: watering_log watering_log_pkey; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_log
    ADD CONSTRAINT watering_log_pkey PRIMARY KEY (id);


--
-- Name: watering_schedule watering_schedule_pkey; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule
    ADD CONSTRAINT watering_schedule_pkey PRIMARY KEY (id);


--
-- Name: watering_schedule_skip watering_schedule_skip_pkey; Type: CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule_skip
    ADD CONSTRAINT watering_schedule_skip_pkey PRIMARY KEY (id);


--
-- Name: idx_notification_created_at; Type: INDEX; Schema: public; Owner: smartgarden
--

CREATE INDEX idx_notification_created_at ON public.notification USING btree (created_at DESC);


--
-- Name: idx_sensor_reading_recorded_at; Type: INDEX; Schema: public; Owner: smartgarden
--

CREATE INDEX idx_sensor_reading_recorded_at ON public.sensor_reading USING btree (recorded_at DESC);


--
-- Name: idx_watering_log_started_at; Type: INDEX; Schema: public; Owner: smartgarden
--

CREATE INDEX idx_watering_log_started_at ON public.watering_log USING btree (started_at DESC);


--
-- Name: idx_watering_schedule_day; Type: INDEX; Schema: public; Owner: smartgarden
--

CREATE INDEX idx_watering_schedule_day ON public.watering_schedule USING btree (day_of_week);


--
-- Name: uq_watering_log_single_running; Type: INDEX; Schema: public; Owner: smartgarden
--

CREATE UNIQUE INDEX uq_watering_log_single_running ON public.watering_log USING btree ((1)) WHERE ((status)::text = 'RUNNING'::text);


--
-- Name: watering_schedule_skip watering_schedule_skip_schedule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: smartgarden
--

ALTER TABLE ONLY public.watering_schedule_skip
    ADD CONSTRAINT watering_schedule_skip_schedule_id_fkey FOREIGN KEY (schedule_id) REFERENCES public.watering_schedule(id) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--

\unrestrict cEDEwtwI30u2MINAPjUe7GKlfTxYWIfQirpUMKLDCQoP2H7I2Is0pTE2KRtwGf4

