# cleanup_workspace.ps1
# Script to safely clean Kino project from technical junk

$ProtectedItems = @(
    ".firebase", ".gradle", ".idea", ".vscode", "admin_panel", "app", 
    "functions", "node_modules", "Restored_Kino", "gradle",
    ".firebaserc", ".gitignore", ".htaccess", ".travis.yml", 
    "build.gradle", "firebase.json", "firestore.rules", 
    "package-lock.json", "package.json", "settings.gradle", 
    "upload_key.jks", "gradlew", "gradlew.bat", "local.properties",
    "cleanup_workspace.ps1", "appAdsTxt"
)

Write-Host "--- Starting Kino project cleanup ---" -ForegroundColor Cyan

# 1. Remove _TRASH_BEFORE_DELETE folder if exists
if (Test-Path "_TRASH_BEFORE_DELETE") {
    Write-Host "Removing _TRASH_BEFORE_DELETE folder..."
    Remove-Item -Path "_TRASH_BEFORE_DELETE" -Recurse -Force -ErrorAction SilentlyContinue
}

# 2. Check items in root
$Items = Get-ChildItem -Path . -Force

$count = 0
foreach ($Item in $Items) {
    if ($ProtectedItems -notcontains $Item.Name) {
        # Remove only items matching junk patterns
        if ($Item.Name -match "^[0-9a-f]{30,}$" -or $Item.Name -match "^\d+\.(jpg|png|jpeg)$" -or $Item.Name -match "^\d{4}-\d{2}-\d{2}\.(jpg|png)$") {
            Remove-Item -Path $Item.FullName -Force -Recurse -ErrorAction SilentlyContinue
            $count++
        }
    }
}

Write-Host "--- Cleanup complete! Removed objects: $count ---" -ForegroundColor Green
