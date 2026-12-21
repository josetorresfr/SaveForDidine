"""items, groups and what the phone needs to synchronise"""

import sqlalchemy as sa
from alembic import op

revision = "0003"
down_revision = "0002"
branch_labels = None
depends_on = None

TIME = sa.DateTime(timezone=True)


def owner() -> sa.Column:
    return sa.Column("user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), nullable=False)


def detail() -> sa.Column:
    return sa.Column("item_id", sa.Uuid(), sa.ForeignKey("items.id", ondelete="CASCADE"), primary_key=True)


def upgrade() -> None:
    op.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm")
    op.add_column("users", sa.Column("forgotten", sa.BigInteger(), nullable=False, server_default="0"))
    op.create_table(
        "groups",
        sa.Column("id", sa.Uuid(), primary_key=True),
        owner(),
        sa.Column("name", sa.String(), nullable=False),
        sa.Column("name_key", sa.String(), nullable=False),
        sa.Column("search", sa.String(), nullable=False),
        sa.Column("position", sa.Integer(), nullable=False),
        sa.Column("revision", sa.BigInteger(), nullable=False),
        sa.UniqueConstraint("user_id", "name_key", name="groups_name_unique"),
    )
    op.create_table(
        "items",
        sa.Column("id", sa.Uuid(), primary_key=True),
        owner(),
        sa.Column("type", sa.String(), nullable=False),
        sa.Column("group_id", sa.Uuid(), sa.ForeignKey("groups.id", ondelete="SET NULL")),
        sa.Column("title", sa.String()),
        sa.Column("note", sa.String()),
        sa.Column("search", sa.String(), nullable=False),
        sa.Column("created_at", TIME, nullable=False),
        sa.Column("changed_at", TIME, nullable=False),
        sa.Column("deleted_at", TIME),
        sa.Column("revision", sa.BigInteger(), nullable=False),
    )
    op.create_index("items_group", "items", ["group_id"])
    op.create_index("items_revision", "items", ["user_id", "revision"])
    # the two lists people see: the library, newest first, and the Trash
    op.create_index(
        "items_newest",
        "items",
        ["user_id", sa.text("created_at DESC"), sa.text("id DESC")],
        postgresql_where=sa.text("deleted_at IS NULL"),
    )
    op.create_index(
        "items_trash", "items", ["user_id", "deleted_at"], postgresql_where=sa.text("deleted_at IS NOT NULL")
    )
    op.create_index(
        "items_search",
        "items",
        ["search"],
        postgresql_using="gin",
        postgresql_ops={"search": "gin_trgm_ops"},
    )
    op.create_table(
        "item_urls",
        detail(),
        owner(),
        sa.Column("address", sa.String(), nullable=False),
        sa.Column("address_key", sa.String(64), nullable=False),
        sa.UniqueConstraint("user_id", "address_key", name="item_urls_address_unique"),
    )
    op.create_table(
        "item_images",
        detail(),
        sa.Column("mime", sa.String(), nullable=False),
        sa.Column("size", sa.Integer(), nullable=False),
        sa.Column("width", sa.Integer(), nullable=False),
        sa.Column("height", sa.Integer(), nullable=False),
    )
    op.create_table(
        "removals",
        sa.Column("user_id", sa.Uuid(), sa.ForeignKey("users.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("id", sa.Uuid(), primary_key=True),
        sa.Column("kind", sa.String(), nullable=False),
        sa.Column("revision", sa.BigInteger(), nullable=False),
        sa.Column("removed_at", TIME, nullable=False, server_default=sa.func.now()),
    )
    op.create_index("removals_revision", "removals", ["user_id", "revision"])
    op.create_table("library", sa.Column("epoch", sa.Uuid(), primary_key=True))
    op.execute("INSERT INTO library VALUES (gen_random_uuid())")


def downgrade() -> None:
    for table in ("library", "removals", "item_images", "item_urls", "items", "groups"):
        op.drop_table(table)
    op.drop_column("users", "forgotten")
