-- Kaporvia initial application schema, based on the finalized Milestone 1 ERD.
-- Supabase-managed auth and storage schemas are not recreated.
-- New user-owned data is private. Physical deletes are not granted to clients.
-- Client updates must filter by expected revision and handle zero updated rows.
CREATE TYPE public.wardrobe_slot AS ENUM ('top','bottom','footwear','outerwear','accessory','other');

CREATE TABLE public.profiles (
    user_id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    display_name varchar(100),
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (display_name IS NULL OR length(btrim(display_name)) > 0)
);

CREATE TABLE public.clothing_categories (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    name varchar(60) NOT NULL CHECK (length(btrim(name)) > 0),
    slot_kind public.wardrobe_slot NOT NULL,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    UNIQUE (id, user_id)
);

CREATE TABLE public.clothing_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    category_id uuid NOT NULL,
    name varchar(120) NOT NULL CHECK (length(btrim(name)) > 0),
    primary_color varchar(40),
    color_hex varchar(7) CHECK (color_hex ~ '^#[0-9A-Fa-f]{6}$'),
    occasion varchar(40),
    brand varchar(80),
    notes text,
    photo_storage_path varchar(512),
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    UNIQUE (id, user_id),
    FOREIGN KEY (category_id, user_id) REFERENCES public.clothing_categories(id, user_id) ON DELETE NO ACTION,
    CHECK (photo_storage_path IS NULL OR photo_storage_path ~ ('^' || user_id::text || '/' || id::text || '/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}[.](jpg|png|webp)$'))
);

CREATE TABLE public.seasonal_collections (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    title varchar(100) NOT NULL CHECK (length(btrim(title)) > 0),
    season_label varchar(40),
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    UNIQUE (id, user_id)
);

CREATE TABLE public.collection_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    collection_id uuid NOT NULL,
    clothing_item_id uuid NOT NULL,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    FOREIGN KEY (collection_id, user_id) REFERENCES public.seasonal_collections(id, user_id) ON DELETE CASCADE,
    FOREIGN KEY (clothing_item_id, user_id) REFERENCES public.clothing_items(id, user_id) ON DELETE CASCADE
);

CREATE TABLE public.outfits (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    title varchar(120) NOT NULL CHECK (length(btrim(title)) > 0),
    occasion varchar(40),
    rating smallint CHECK (rating BETWEEN 1 AND 5),
    notes text,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    UNIQUE (id, user_id)
);

CREATE TABLE public.outfit_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    outfit_id uuid NOT NULL,
    clothing_item_id uuid NOT NULL,
    slot public.wardrobe_slot NOT NULL,
    slot_position smallint NOT NULL DEFAULT 0 CHECK (slot_position >= 0),
    canvas_x numeric(7,6) CHECK (canvas_x BETWEEN 0 AND 1),
    canvas_y numeric(7,6) CHECK (canvas_y BETWEEN 0 AND 1),
    canvas_scale numeric(6,4) CHECK (canvas_scale BETWEEN 0.1 AND 5),
    canvas_rotation numeric(6,2) CHECK (canvas_rotation BETWEEN -180 AND 180),
    canvas_layer integer CHECK (canvas_layer >= 0),
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    FOREIGN KEY (outfit_id, user_id) REFERENCES public.outfits(id, user_id) ON DELETE CASCADE,
    FOREIGN KEY (clothing_item_id, user_id) REFERENCES public.clothing_items(id, user_id) ON DELETE CASCADE,
    CHECK ((canvas_x IS NULL) = (canvas_y IS NULL))
);

CREATE TABLE public.calendar_plans (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    outfit_id uuid NOT NULL,
    wear_date date NOT NULL,
    note text,
    reminder_enabled boolean NOT NULL DEFAULT false,
    reminder_at timestamptz,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    FOREIGN KEY (outfit_id, user_id) REFERENCES public.outfits(id, user_id) ON DELETE CASCADE,
    CHECK (NOT reminder_enabled OR reminder_at IS NOT NULL)
);

CREATE TABLE public.packing_lists (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    title varchar(120) NOT NULL CHECK (length(btrim(title)) > 0),
    start_date date,
    end_date date,
    notes text,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    UNIQUE (id, user_id),
    CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);

CREATE TABLE public.packing_items (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(user_id) ON DELETE CASCADE,
    packing_list_id uuid NOT NULL,
    clothing_item_id uuid NOT NULL,
    is_packed boolean NOT NULL DEFAULT false,
    packed_at timestamptz,
    revision integer NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    FOREIGN KEY (packing_list_id, user_id) REFERENCES public.packing_lists(id, user_id) ON DELETE CASCADE,
    FOREIGN KEY (clothing_item_id, user_id) REFERENCES public.clothing_items(id, user_id) ON DELETE CASCADE,
    CHECK (is_packed = (packed_at IS NOT NULL))
);

-- Active uniqueness; tombstones remain visible to the owner for synchronization.
CREATE UNIQUE INDEX clothing_categories_active_name_uq ON public.clothing_categories (user_id, lower(btrim(name))) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX seasonal_collections_active_title_uq ON public.seasonal_collections (user_id, lower(btrim(title))) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX clothing_items_photo_path_uq ON public.clothing_items (photo_storage_path) WHERE photo_storage_path IS NOT NULL;
CREATE UNIQUE INDEX collection_items_active_pair_uq ON public.collection_items (collection_id, clothing_item_id) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX outfit_items_active_pair_uq ON public.outfit_items (outfit_id, clothing_item_id) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX outfit_items_active_position_uq ON public.outfit_items (outfit_id, slot, slot_position) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX calendar_plans_active_date_uq ON public.calendar_plans (user_id, wear_date) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX packing_items_active_pair_uq ON public.packing_items (packing_list_id, clothing_item_id) WHERE deleted_at IS NULL;

CREATE INDEX clothing_items_category_id_idx ON public.clothing_items (user_id, category_id);
CREATE INDEX clothing_items_name_idx ON public.clothing_items (user_id, name);
CREATE INDEX clothing_items_occasion_idx ON public.clothing_items (user_id, occasion);
CREATE INDEX collection_items_collection_id_idx ON public.collection_items (user_id, collection_id);
CREATE INDEX collection_items_clothing_item_id_idx ON public.collection_items (user_id, clothing_item_id);
CREATE INDEX outfits_title_idx ON public.outfits (user_id, title);
CREATE INDEX outfit_items_outfit_id_idx ON public.outfit_items (user_id, outfit_id);
CREATE INDEX outfit_items_clothing_item_id_idx ON public.outfit_items (user_id, clothing_item_id);
CREATE INDEX calendar_plans_outfit_id_idx ON public.calendar_plans (user_id, outfit_id);
CREATE INDEX packing_lists_start_date_idx ON public.packing_lists (user_id, start_date);
CREATE INDEX packing_items_packing_list_id_idx ON public.packing_items (user_id, packing_list_id);
CREATE INDEX packing_items_clothing_item_id_idx ON public.packing_items (user_id, clothing_item_id);

-- Private trigger functions, never callable via the public Data API.
CREATE SCHEMA kaporvia_private;
REVOKE ALL ON SCHEMA kaporvia_private FROM PUBLIC, anon, authenticated;
CREATE FUNCTION kaporvia_private.bump_revision() RETURNS trigger
LANGUAGE plpgsql SET search_path = '' AS $$
BEGIN
    NEW.revision := OLD.revision + 1;
    NEW.updated_at := clock_timestamp();
    RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION kaporvia_private.bump_revision() FROM PUBLIC, anon, authenticated;

CREATE FUNCTION kaporvia_private.create_profile() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
BEGIN
    INSERT INTO public.profiles (user_id, display_name)
    VALUES (NEW.id, nullif(left(btrim(coalesce(NEW.raw_user_meta_data ->> 'full_name', NEW.raw_user_meta_data ->> 'name', '')),100),''))
    ON CONFLICT (user_id) DO NOTHING;
    RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION kaporvia_private.create_profile() FROM PUBLIC, anon, authenticated;
CREATE TRIGGER kaporvia_on_auth_user_created AFTER INSERT ON auth.users
FOR EACH ROW EXECUTE FUNCTION kaporvia_private.create_profile();
-- Cover any accounts created before the migration.
INSERT INTO public.profiles (user_id, display_name)
SELECT id, nullif(left(btrim(coalesce(raw_user_meta_data ->> 'full_name', raw_user_meta_data ->> 'name', '')),100),'')
FROM auth.users ON CONFLICT (user_id) DO NOTHING;

GRANT USAGE ON SCHEMA public TO authenticated;
GRANT USAGE ON TYPE public.wardrobe_slot TO authenticated;

ALTER TABLE public.profiles ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.profiles TO authenticated;
CREATE POLICY owner_select ON public.profiles FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.profiles FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.profiles FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT UPDATE (display_name) ON TABLE public.profiles TO authenticated;

ALTER TABLE public.clothing_categories ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.clothing_categories FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.clothing_categories TO authenticated;
CREATE POLICY owner_select ON public.clothing_categories FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.clothing_categories FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.clothing_categories FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, name, slot_kind, deleted_at) ON TABLE public.clothing_categories TO authenticated;
GRANT UPDATE (name, slot_kind, deleted_at) ON TABLE public.clothing_categories TO authenticated;
CREATE POLICY owner_insert ON public.clothing_categories FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX clothing_categories_owner_sync_idx ON public.clothing_categories (user_id, updated_at, id);

ALTER TABLE public.clothing_items ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.clothing_items FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.clothing_items TO authenticated;
CREATE POLICY owner_select ON public.clothing_items FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.clothing_items FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.clothing_items FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, category_id, name, primary_color, color_hex, occasion, brand, notes, photo_storage_path, deleted_at) ON TABLE public.clothing_items TO authenticated;
GRANT UPDATE (category_id, name, primary_color, color_hex, occasion, brand, notes, photo_storage_path, deleted_at) ON TABLE public.clothing_items TO authenticated;
CREATE POLICY owner_insert ON public.clothing_items FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX clothing_items_owner_sync_idx ON public.clothing_items (user_id, updated_at, id);

ALTER TABLE public.seasonal_collections ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.seasonal_collections FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.seasonal_collections TO authenticated;
CREATE POLICY owner_select ON public.seasonal_collections FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.seasonal_collections FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.seasonal_collections FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, title, season_label, deleted_at) ON TABLE public.seasonal_collections TO authenticated;
GRANT UPDATE (title, season_label, deleted_at) ON TABLE public.seasonal_collections TO authenticated;
CREATE POLICY owner_insert ON public.seasonal_collections FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX seasonal_collections_owner_sync_idx ON public.seasonal_collections (user_id, updated_at, id);

ALTER TABLE public.collection_items ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.collection_items FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.collection_items TO authenticated;
CREATE POLICY owner_select ON public.collection_items FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.collection_items FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.collection_items FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, collection_id, clothing_item_id, deleted_at) ON TABLE public.collection_items TO authenticated;
GRANT UPDATE (collection_id, clothing_item_id, deleted_at) ON TABLE public.collection_items TO authenticated;
CREATE POLICY owner_insert ON public.collection_items FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX collection_items_owner_sync_idx ON public.collection_items (user_id, updated_at, id);

ALTER TABLE public.outfits ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.outfits FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.outfits TO authenticated;
CREATE POLICY owner_select ON public.outfits FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.outfits FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.outfits FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, title, occasion, rating, notes, deleted_at) ON TABLE public.outfits TO authenticated;
GRANT UPDATE (title, occasion, rating, notes, deleted_at) ON TABLE public.outfits TO authenticated;
CREATE POLICY owner_insert ON public.outfits FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX outfits_owner_sync_idx ON public.outfits (user_id, updated_at, id);

ALTER TABLE public.outfit_items ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.outfit_items FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.outfit_items TO authenticated;
CREATE POLICY owner_select ON public.outfit_items FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.outfit_items FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.outfit_items FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, outfit_id, clothing_item_id, slot, slot_position, canvas_x, canvas_y, canvas_scale, canvas_rotation, canvas_layer, deleted_at) ON TABLE public.outfit_items TO authenticated;
GRANT UPDATE (outfit_id, clothing_item_id, slot, slot_position, canvas_x, canvas_y, canvas_scale, canvas_rotation, canvas_layer, deleted_at) ON TABLE public.outfit_items TO authenticated;
CREATE POLICY owner_insert ON public.outfit_items FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX outfit_items_owner_sync_idx ON public.outfit_items (user_id, updated_at, id);

ALTER TABLE public.calendar_plans ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.calendar_plans FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.calendar_plans TO authenticated;
CREATE POLICY owner_select ON public.calendar_plans FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.calendar_plans FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.calendar_plans FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, outfit_id, wear_date, note, reminder_enabled, reminder_at, deleted_at) ON TABLE public.calendar_plans TO authenticated;
GRANT UPDATE (outfit_id, wear_date, note, reminder_enabled, reminder_at, deleted_at) ON TABLE public.calendar_plans TO authenticated;
CREATE POLICY owner_insert ON public.calendar_plans FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX calendar_plans_owner_sync_idx ON public.calendar_plans (user_id, updated_at, id);

ALTER TABLE public.packing_lists ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.packing_lists FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.packing_lists TO authenticated;
CREATE POLICY owner_select ON public.packing_lists FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.packing_lists FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.packing_lists FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, title, start_date, end_date, notes, deleted_at) ON TABLE public.packing_lists TO authenticated;
GRANT UPDATE (title, start_date, end_date, notes, deleted_at) ON TABLE public.packing_lists TO authenticated;
CREATE POLICY owner_insert ON public.packing_lists FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX packing_lists_owner_sync_idx ON public.packing_lists (user_id, updated_at, id);

ALTER TABLE public.packing_items ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.packing_items FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.packing_items TO authenticated;
CREATE POLICY owner_select ON public.packing_items FOR SELECT TO authenticated USING ((SELECT auth.uid()) = user_id);
CREATE POLICY owner_update ON public.packing_items FOR UPDATE TO authenticated USING ((SELECT auth.uid()) = user_id) WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE TRIGGER bump_revision BEFORE UPDATE ON public.packing_items FOR EACH ROW EXECUTE FUNCTION kaporvia_private.bump_revision();
GRANT INSERT (id, user_id, packing_list_id, clothing_item_id, is_packed, packed_at, deleted_at) ON TABLE public.packing_items TO authenticated;
GRANT UPDATE (packing_list_id, clothing_item_id, is_packed, packed_at, deleted_at) ON TABLE public.packing_items TO authenticated;
CREATE POLICY owner_insert ON public.packing_items FOR INSERT TO authenticated WITH CHECK ((SELECT auth.uid()) = user_id);
CREATE INDEX packing_items_owner_sync_idx ON public.packing_items (user_id, updated_at, id);

-- Private wardrobe images. Immutable file names: user UUID / item UUID / photo UUID.ext.
-- Upload a new file for replacement, update the record using its expected revision,
-- then delete the former file through Storage API (never delete storage.objects via SQL).
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES ('wardrobe-photos', 'wardrobe-photos', false, 2097152,
        ARRAY['image/jpeg', 'image/png', 'image/webp']);

CREATE POLICY kaporvia_photo_select ON storage.objects FOR SELECT TO authenticated USING (bucket_id = 'wardrobe-photos' AND (storage.foldername(name))[1] = (SELECT auth.uid())::text AND name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}[.](jpg|png|webp)$');
CREATE POLICY kaporvia_photo_insert ON storage.objects FOR INSERT TO authenticated WITH CHECK (bucket_id = 'wardrobe-photos' AND (storage.foldername(name))[1] = (SELECT auth.uid())::text AND name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}[.](jpg|png|webp)$');
CREATE POLICY kaporvia_photo_delete ON storage.objects FOR DELETE TO authenticated USING (bucket_id = 'wardrobe-photos' AND (storage.foldername(name))[1] = (SELECT auth.uid())::text AND name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}[.](jpg|png|webp)$');
-- No UPDATE policy: new uploads always use new photo UUIDs; no upsert.

