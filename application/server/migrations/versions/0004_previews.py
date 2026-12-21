"""link previews made by the worker"""

import sqlalchemy as sa
from alembic import op

revision = "0004"
down_revision = "0003"
branch_labels = None
depends_on = None


def upgrade() -> None:
    # Links already saved get their preview too
    op.add_column("item_urls", sa.Column("preview", sa.String(8), nullable=False, server_default="waiting"))
    op.add_column("item_urls", sa.Column("attempts", sa.Integer(), nullable=False, server_default="0"))
    op.add_column(
        "item_urls",
        sa.Column("next_attempt", sa.DateTime(timezone=True), nullable=False, server_default=sa.func.now()),
    )
    op.add_column("item_urls", sa.Column("picture", sa.Boolean(), nullable=False, server_default="false"))
    op.create_index(
        "item_urls_waiting", "item_urls", ["next_attempt"], postgresql_where=sa.text("preview = 'waiting'")
    )


def downgrade() -> None:
    op.drop_index("item_urls_waiting", "item_urls")
    for column in ("picture", "next_attempt", "attempts", "preview"):
        op.drop_column("item_urls", column)
