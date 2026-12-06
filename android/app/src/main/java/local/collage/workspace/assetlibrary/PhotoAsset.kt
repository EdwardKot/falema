package local.collage.workspace.assetlibrary

import local.collage.workspace.layout.PixelSize

enum class AssetSourceKind {
    DirectLocalFile,
    SafFolder,
    SystemGallery,
}

data class PhotoAsset(
    val id: String,
    val uriString: String,
    val displayName: String,
    val folderId: String,
    val size: PixelSize,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String,
    val sourceKind: AssetSourceKind,
    val isSizeResolved: Boolean = false,
    val isHdr: Boolean = false,
) {
    val aspectRatio: Float
        get() = if (size.width > 0 && size.height > 0) {
            size.width.toFloat() / size.height.toFloat()
        } else {
            4f / 3f
        }
}

data class FolderNode(
    val id: String,
    val title: String,
    val treeUriString: String?,
    val documentId: String?,
    val parentId: String?,
    val depth: Int,
    val photoCount: Int,
    val isSystemGallery: Boolean = false,
    val isDirectLocal: Boolean = false,
    val hasChildren: Boolean = false,
)

data class AssetLibraryState(
    val hasAllFilesAccess: Boolean = false,
    val rootTreeUriString: String? = null,
    val folders: List<FolderNode> = emptyList(),
    val selectedFolderId: String? = null,
    val allAssets: Map<String, PhotoAsset> = emptyMap(),
    val visibleAssets: List<PhotoAsset> = emptyList(),
    val loading: Boolean = false,
    val errorMessage: String? = null,
) {
    val assetSizes: Map<String, PixelSize>
        get() = allAssets.mapValues { it.value.size }
}
