from django.db import migrations


def add_index(apps, schema_editor):
    if schema_editor.connection.vendor == "postgresql":
        schema_editor.execute(
            "CREATE INDEX botanic_library_categories ON plants_botanicalspecies USING gin (categories jsonb_path_ops)"
        )


def remove_index(apps, schema_editor):
    if schema_editor.connection.vendor == "postgresql":
        schema_editor.execute("DROP INDEX botanic_library_categories")


class Migration(migrations.Migration):
    dependencies = [("plants", "0045_botanical_higher_classification")]
    operations = [migrations.RunPython(add_index, remove_index)]
