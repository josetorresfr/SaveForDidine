"""theme chosen by each person"""

import sqlalchemy as sa
from alembic import op

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("users", sa.Column("theme", sa.String(16)))
    op.create_check_constraint("users_theme_check", "users", "theme IN ('turquoise', 'garden', 'album')")


def downgrade() -> None:
    op.drop_column("users", "theme")
