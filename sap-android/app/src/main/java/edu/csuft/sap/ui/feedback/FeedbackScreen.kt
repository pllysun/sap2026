package edu.csuft.sap.ui.feedback

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import edu.csuft.sap.data.remote.dto.FeedbackCommentDto
import edu.csuft.sap.data.remote.dto.FeedbackIssueDto
import edu.csuft.sap.data.repository.FeedbackImageUpload
import edu.csuft.sap.ui.common.LoadingBox
import edu.csuft.sap.ui.common.SapConfirmDialog
import edu.csuft.sap.ui.common.SapContentState
import edu.csuft.sap.ui.common.SapPrimaryButton
import edu.csuft.sap.ui.common.SapSectionCard
import edu.csuft.sap.ui.common.SapSectionHeader
import edu.csuft.sap.ui.common.SapStateContent
import edu.csuft.sap.ui.common.SapStatusBanner
import edu.csuft.sap.ui.common.SapTextField
import edu.csuft.sap.ui.common.SapTopBar
import edu.csuft.sap.ui.icons.AppIcons
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class FeedbackRoute { LIST, CREATE, DETAIL }

private const val MAX_FEEDBACK_IMAGES = 4
private const val MAX_FEEDBACK_IMAGE_BYTES = 8 * 1024 * 1024

private data class SelectedFeedbackImage(
    val uri: Uri,
    val upload: FeedbackImageUpload,
)

internal data class FeedbackFormErrors(
    val titleError: String? = null,
    val contentError: String? = null,
) {
    val hasErrors: Boolean get() = titleError != null || contentError != null
}

internal fun validateFeedbackForm(title: String, content: String): FeedbackFormErrors {
    val cleanTitle = title.trim()
    val cleanContent = content.trim()
    return FeedbackFormErrors(
        titleError = if (cleanTitle.length !in 4..120) "标题须为 4～120 个字符" else null,
        contentError = if (cleanContent.length !in 10..5000) "请用 10～5000 个字符描述问题或建议" else null,
    )
}

internal data class FeedbackBadgeTone(
    val container: Color,
    val content: Color,
)

internal fun feedbackStatusTone(status: String, colors: ColorScheme): FeedbackBadgeTone =
    if (status == "OPEN") FeedbackBadgeTone(colors.primaryContainer, colors.onPrimaryContainer)
    else FeedbackBadgeTone(colors.surfaceVariant, colors.onSurfaceVariant)

internal fun feedbackCategoryTone(category: String, colors: ColorScheme): FeedbackBadgeTone = when (category) {
    "BUG" -> FeedbackBadgeTone(colors.errorContainer, colors.onErrorContainer)
    "FEATURE" -> FeedbackBadgeTone(Color(0xFFE7EFF7), Color(0xFF23496D))
    "EXPERIENCE" -> FeedbackBadgeTone(Color(0xFFF5ECDB), Color(0xFF6B4411))
    else -> FeedbackBadgeTone(colors.surfaceVariant, colors.onSurfaceVariant)
}

internal val feedbackCategories = listOf(
    "BUG" to "问题反馈",
    "FEATURE" to "功能建议",
    "EXPERIENCE" to "体验优化",
    "OTHER" to "其他",
)

private val feedbackCategoryDetails = listOf(
    Triple("BUG", "问题反馈", "异常、闪退或显示错位"),
    Triple("FEATURE", "功能建议", "新能力或流程优化"),
    Triple("EXPERIENCE", "体验优化", "排版、交互或可读性"),
    Triple("OTHER", "其他", "其它使用疑问"),
)

/** App 内嵌的软协课表 Issue 中心。 */
@Composable
fun FeedbackScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    vm: FeedbackViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    var route by remember { mutableStateOf(FeedbackRoute.LIST) }
    val context = LocalContext.current

    BackHandler {
        when (route) {
            FeedbackRoute.LIST -> onBack()
            FeedbackRoute.CREATE -> if (!state.submitting) route = FeedbackRoute.LIST
            FeedbackRoute.DETAIL -> { vm.clearDetail(); route = FeedbackRoute.LIST }
        }
    }

    LaunchedEffect(state.notice) {
        state.notice?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            vm.consumeNotice()
        }
    }

    state.quotaMessage?.let { message ->
        AlertDialog(
            onDismissRequest = vm::consumeQuotaMessage,
            title = { Text("暂时无法提交") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = vm::consumeQuotaMessage) { Text("知道了") }
            },
        )
    }

    when (route) {
        FeedbackRoute.LIST -> FeedbackListContent(
            modifier = modifier,
            state = state,
            onBack = onBack,
            onCreate = { vm.clearCreateError(); route = FeedbackRoute.CREATE },
            onOpen = { id -> route = FeedbackRoute.DETAIL; vm.open(id) },
            onRefresh = vm::refresh,
            onStatus = vm::setStatus,
            onCategory = vm::setCategory,
            onMine = vm::setMine,
            onSearch = vm::search,
        )
        FeedbackRoute.CREATE -> FeedbackCreate(
            modifier = modifier,
            state = state,
            onBack = { route = FeedbackRoute.LIST },
            onClearError = vm::clearCreateError,
            onSubmit = { title, content, category, images ->
                vm.create(title, content, category, images) { route = FeedbackRoute.DETAIL }
            },
        )
        FeedbackRoute.DETAIL -> FeedbackDetail(
            modifier = modifier,
            state = state,
            onBack = { vm.clearDetail(); route = FeedbackRoute.LIST },
            onComment = vm::comment,
            onClose = vm::closeIssue,
            onRetry = { state.detailId?.let(vm::open) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackListContent(
    modifier: Modifier,
    state: FeedbackViewModel.UiState,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (Long) -> Unit,
    onRefresh: () -> Unit,
    onStatus: (String) -> Unit,
    onCategory: (String) -> Unit,
    onMine: (Boolean) -> Unit,
    onSearch: (String) -> Unit,
) {
    var keyword by remember(state.keyword) { mutableStateOf(state.keyword) }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        FeedbackTopBar("意见反馈", onBack) {
            TextButton(onClick = onCreate, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("新建")
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                SapSectionCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("一起把软协课表做得更好", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "提交问题或建议，查看大家的反馈和维护者处理进度。相同问题可以直接在已有 Issue 下补充。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        SapPrimaryButton(
                            label = "提交新反馈",
                            onClick = onCreate,
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        )
                    }
                }
            }
            item(key = "search") {
                SapTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = "搜索反馈",
                    placeholder = "输入功能或问题关键词",
                    leadingIcon = { Icon(AppIcons.Search, null, Modifier.size(20.dp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(keyword) }),
                    trailingIcon = {
                        IconButton(onClick = { onSearch(keyword) }) {
                            Icon(AppIcons.ArrowRight, "执行搜索", Modifier.size(20.dp))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item(key = "status-filters") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf("OPEN" to "开放", "CLOSED" to "已关闭", "ALL" to "全部").forEach { item ->
                        FilterChip(
                            selected = state.status == item.first,
                            onClick = { onStatus(item.first) },
                            label = { Text(item.second) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    FilterChip(
                        selected = state.mine,
                        onClick = { onMine(!state.mine) },
                        label = { Text("我的") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            item(key = "category-filters") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = state.category == "ALL",
                        onClick = { onCategory("ALL") },
                        label = { Text("全部分类") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    feedbackCategories.forEach { item ->
                        FilterChip(
                            selected = state.category == item.first,
                            onClick = { onCategory(item.first) },
                            label = { Text(item.second) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
            item(key = "count-bar") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${state.total} 条反馈",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRefresh,
                        enabled = !state.loading,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("刷新") }
                }
            }
            if (state.loading && state.issues.isEmpty()) {
                item(key = "loading") {
                    SapStateContent("正在加载反馈…", state = SapContentState.Loading)
                }
            } else if (state.error != null && state.issues.isEmpty()) {
                item(key = "error") {
                    EmptyOrError(state.error, "重新加载", onRefresh)
                }
            } else if (state.issues.isEmpty()) {
                item(key = "empty") { EmptyOrError("没有符合条件的反馈", null, null) }
            } else {
                items(state.issues, key = { it.id }) { issue ->
                    IssueCard(issue, onClick = { onOpen(issue.id) })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IssueCard(issue: FeedbackIssueDto, onClick: () -> Unit) {
    SapSectionCard(onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StatusPill(issue.status)
                    CategoryPill(issue.categoryText, issue.category)
                }
                Text("#${issue.id}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                issue.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                issue.content.replace("\n", " "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "${issue.reporterName ?: "用户"} · ${shortDate(issue.updatedAt)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (issue.mine) {
                    Text("我的", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (issue.images.isNotEmpty()) {
                    Text(
                        "图片 ${issue.images.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "回复 ${issue.commentCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FeedbackCreate(
    modifier: Modifier,
    state: FeedbackViewModel.UiState,
    onBack: () -> Unit,
    onClearError: () -> Unit,
    onSubmit: (String, String, String, List<FeedbackImageUpload>) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("BUG") }
    var fieldErrors by remember { mutableStateOf(FeedbackFormErrors()) }
    var selectedImages by remember { mutableStateOf<List<SelectedFeedbackImage>>(emptyList()) }
    var imageError by remember { mutableStateOf<String?>(null) }
    var readingImages by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 反馈附件属于一次性选图：使用系统 Photo Picker 按所选 URI 授权，不申请整座相册的读取权限。
    // launcher 只会在用户点击“上传图片”时启动，进入反馈页本身不会触发任何授权 UI。
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_FEEDBACK_IMAGES),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            readingImages = true
            imageError = null
            val merged = (selectedImages.map { it.uri } + uris).distinct().take(MAX_FEEDBACK_IMAGES)
            runCatching { prepareFeedbackImages(context, merged) }
                .onSuccess { selectedImages = it }
                .onFailure { imageError = it.message ?: "图片读取失败，请重新选择" }
            readingImages = false
        }
    }
    FeedbackCreateContent(
        modifier = modifier,
        category = category,
        onCategoryChange = { category = it },
        title = title,
        onTitleChange = {
            if (it.length <= 120) {
                title = it
                if (fieldErrors.titleError != null) fieldErrors = fieldErrors.copy(titleError = null)
                if (state.createError != null) onClearError()
            }
        },
        titleError = fieldErrors.titleError,
        content = content,
        onContentChange = {
            if (it.length <= 5000) {
                content = it
                if (fieldErrors.contentError != null) fieldErrors = fieldErrors.copy(contentError = null)
                if (state.createError != null) onClearError()
            }
        },
        contentError = fieldErrors.contentError,
        selectedImageUris = selectedImages.map { it.uri },
        readingImages = readingImages,
        imageError = imageError,
        submitting = state.submitting,
        submitError = state.createError,
        submitSuccessMessage = null,
        onBack = onBack,
        onPickImages = {
            imageError = null
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onRemoveImage = { uri -> selectedImages = selectedImages.filterNot { it.uri == uri } },
        onSubmit = {
            val validation = validateFeedbackForm(title, content)
            if (validation.hasErrors) {
                fieldErrors = validation
            } else {
                fieldErrors = FeedbackFormErrors()
                onSubmit(title, content, category, selectedImages.map { it.upload })
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackCreateContent(
    category: String,
    onCategoryChange: (String) -> Unit,
    title: String,
    onTitleChange: (String) -> Unit,
    titleError: String?,
    content: String,
    onContentChange: (String) -> Unit,
    contentError: String?,
    selectedImageUris: List<Uri>,
    readingImages: Boolean,
    imageError: String?,
    submitting: Boolean,
    submitError: String?,
    submitSuccessMessage: String?,
    onBack: () -> Unit,
    onPickImages: () -> Unit,
    onRemoveImage: (Uri) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    titleLabel: String = "标题",
    contentLabel: String = "详细描述",
    submitLabel: String = "提交 Issue",
) {
    val editable = !submitting
    val formListState = rememberLazyListState()
    LaunchedEffect(submitError) {
        if (!submitError.isNullOrBlank()) {
            val itemCount = snapshotFlow { formListState.layoutInfo.totalItemsCount }.first { it > 0 }
            formListState.scrollToItem(itemCount - 1)
        }
    }
    val fontScale = LocalDensity.current.fontScale
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().background(colors.background).imePadding()) {
        SapTopBar("提交反馈", onBack = onBack, backEnabled = !submitting)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val singleColumn = maxWidth < 340.dp && fontScale >= 1.5f
            LazyColumn(
                Modifier.fillMaxSize(),
                state = formListState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!submitSuccessMessage.isNullOrBlank()) {
                    item(key = "success-banner") {
                        SapStatusBanner(
                            title = "反馈已提交",
                            message = submitSuccessMessage,
                            isError = false,
                        )
                    }
                }
                item(key = "category") {
                    SapSectionHeader("第一步 · 选择问题类型")
                    // 变体 C：2×2 带副标题的大触控单选格（极窄超大字退化为单列）
                    Column(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (singleColumn) {
                            feedbackCategoryDetails.forEach { (id, label, desc) ->
                                FeedbackCategoryTile(
                                    label = label,
                                    description = desc,
                                    selected = category == id,
                                    enabled = editable,
                                    onClick = { onCategoryChange(id) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        } else {
                            feedbackCategoryDetails.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { (id, label, desc) ->
                                        FeedbackCategoryTile(
                                            label = label,
                                            description = desc,
                                            selected = category == id,
                                            enabled = editable,
                                            onClick = { onCategoryChange(id) },
                                            modifier = Modifier.weight(1f).fillMaxHeight(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "fields-and-attachments") {
                    SapSectionHeader("第二步 · 填写说明与附件")
                    SapSectionCard {
                        Column(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SapTextField(
                                value = title,
                                onValueChange = onTitleChange,
                                label = titleLabel,
                                placeholder = "例如：第 15 周周三下午教室显示偏窄",
                                supportingText = "简洁说明问题或建议（${title.length}/120）",
                                errorMessage = titleError,
                                enabled = editable,
                                singleLine = false,
                                minLines = 1,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SapTextField(
                                value = content,
                                onValueChange = onContentChange,
                                label = contentLabel,
                                placeholder = "发生了什么？你希望怎样改进？如能复现，请写清操作步骤。",
                                supportingText = "至少 10 个字符（${content.length}/5000）",
                                errorMessage = contentError,
                                enabled = editable,
                                singleLine = false,
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            HorizontalDivider(color = colors.outlineVariant)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val attachmentLabel = if (singleColumn) {
                                    Modifier.fillMaxWidth()
                                } else {
                                    Modifier.weight(1f).align(Alignment.CenterVertically)
                                }
                                Column(attachmentLabel) {
                                    Text("图片附件（可选）", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "最多 $MAX_FEEDBACK_IMAGES 张，单张不超过 8MB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                OutlinedButton(
                                    onClick = onPickImages,
                                    enabled = !readingImages && editable && selectedImageUris.size < MAX_FEEDBACK_IMAGES,
                                    modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 48.dp),
                                    shape = MaterialTheme.shapes.medium,
                                ) {
                                    if (readingImages) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Text("读取中…", modifier = Modifier.padding(start = 6.dp))
                                    } else {
                                        Text(if (selectedImageUris.isEmpty()) "上传图片" else "继续添加")
                                    }
                                }
                            }
                            Text(
                                "仅在点击后打开系统图片选择器，并只读取你选中的图片。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            if (selectedImageUris.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(selectedImageUris, key = { it.toString() }) { uri ->
                                        Box(Modifier.size(92.dp)) {
                                            AsyncImage(
                                                model = uri,
                                                contentDescription = "待上传反馈图片",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                                            )
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopEnd)
                                                    .size(48.dp)
                                                    .clickable(
                                                        enabled = editable,
                                                        role = Role.Button,
                                                        onClickLabel = "移除图片",
                                                    ) { onRemoveImage(uri) },
                                                contentAlignment = Alignment.TopEnd,
                                            ) {
                                                Box(
                                                    Modifier
                                                        .padding(4.dp)
                                                        .size(24.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xCC1F2329)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(AppIcons.Close, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            imageError?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.error,
                                )
                            }
                        }
                    }
                }
                item(key = "submit") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!submitError.isNullOrBlank()) {
                            SapStatusBanner(title = "提交失败", message = submitError, isError = true)
                        }
                        SapPrimaryButton(
                            label = if (submitError.isNullOrBlank()) submitLabel else "重新提交",
                            onClick = onSubmit,
                            enabled = !readingImages,
                            loadingLabel = if (submitting) "提交中…" else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackCategoryTile(
    label: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val bg = if (selected) colors.primaryContainer else colors.surface
    val borderColor = if (selected) colors.primary else colors.outlineVariant
    val titleColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.56f)
        selected -> colors.primary
        else -> colors.onSurface
    }
    val descColor = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.72f)
        selected -> colors.onPrimaryContainer
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.medium)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = titleColor)
                if (selected) {
                    Icon(
                        AppIcons.Check,
                        contentDescription = null,
                        tint = titleColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(description, style = MaterialTheme.typography.bodySmall, color = descColor)
        }
    }
}

@Composable
private fun FeedbackDetail(
    modifier: Modifier,
    state: FeedbackViewModel.UiState,
    onBack: () -> Unit,
    onComment: (String, Long?) -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
) {
    val issue = state.detail
    var reply by remember(issue?.id, issue?.commentCount) { mutableStateOf("") }
    var replyTarget by remember(issue?.id, issue?.commentCount) { mutableStateOf<FeedbackCommentDto?>(null) }
    var showReplyConfirm by remember { mutableStateOf(false) }
    var showCloseConfirm by remember { mutableStateOf(false) }
    var previewImage by remember(issue?.id) { mutableStateOf<String?>(null) }
    val visibleReplyCounts = remember(issue?.id) { mutableStateMapOf<Long, Int>() }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        FeedbackTopBar(
            issue?.let { "Issue #${it.id}" } ?: "反馈详情",
            onBack,
        ) {
            if (issue?.canClose == true && issue.status == "OPEN") {
                TextButton(
                    onClick = { showCloseConfirm = true },
                    enabled = !state.closing && !state.submitting,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (state.closing) "关闭中…" else "关闭")
                }
            }
        }
        when {
            state.detailLoading -> Box(Modifier.weight(1f).fillMaxWidth()) { LoadingBox() }
            issue == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyOrError(state.error ?: "反馈加载失败", "重试", onRetry)
            }
            else -> {
                val canReply = issue.status == "OPEN" && issue.canComment
                val threads = remember(issue.comments) { feedbackCommentThreads(issue.comments) }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.createdIssueId == issue.id) {
                        item(key = "submitted") {
                            SapStatusBanner("反馈已提交，可以在此查看处理进度。")
                        }
                    }
                    item(key = "issue-body") {
                        SapSectionCard {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    StatusPill(issue.status)
                                    CategoryPill(issue.categoryText, issue.category)
                                }
                                Text(
                                    issue.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                                Text(
                                    "${issue.reporterName ?: "用户"} 提交于 ${formatDate(issue.createdAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 14.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                                Text(issue.content, style = MaterialTheme.typography.bodyMedium)
                                if (issue.images.isNotEmpty()) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                                        modifier = Modifier.padding(top = 14.dp),
                                    ) {
                                        items(issue.images, key = { it }) { url ->
                                            AsyncImage(
                                                model = url,
                                                contentDescription = "反馈图片",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(92.dp).clip(RoundedCornerShape(10.dp))
                                                    .clickable { previewImage = url },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (issue.status == "CLOSED") {
                        item(key = "closed-banner") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(AppIcons.Check, null, Modifier.padding(end = 8.dp).size(18.dp))
                                        Text("该 Issue 已关闭", style = MaterialTheme.typography.titleSmall)
                                    }
                                    Text(
                                        "由 ${issue.closedByName ?: "用户"} 关闭于 ${formatDate(issue.closedAt)}。如问题仍存在，请新建反馈并引用 #${issue.id}。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "timeline-heading") {
                        Text(
                            "讨论时间线 · ${issue.commentCount} 条回复",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    if (issue.comments.isEmpty()) {
                        item(key = "empty-comments") { EmptyOrError("暂时还没有回复", null, null) }
                    } else {
                        items(threads, key = { it.root.id }) { thread ->
                            val shown = visibleReplyCounts[thread.root.id] ?: FEEDBACK_REPLY_PAGE_SIZE
                            CommentThreadCard(
                                thread = thread,
                                visibleReplies = shown,
                                canReply = canReply,
                                onReply = {
                                    replyTarget = it
                                    showReplyConfirm = false
                                },
                                onShowMore = {
                                    visibleReplyCounts[thread.root.id] =
                                        nextVisibleReplyCount(shown, thread.replies.size)
                                },
                            )
                        }
                    }
                    state.error?.let { message ->
                        item(key = "detail-error") {
                            SapStatusBanner(message = message, isError = true)
                        }
                    }
                }
                if (canReply) {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                            replyTarget?.let { target ->
                                Row(
                                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "正在回复 ${target.authorName ?: "用户"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { replyTarget = null },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) { Text("取消") }
                                }
                            }
                            SapTextField(
                                value = reply,
                                onValueChange = { if (it.length <= 2000) reply = it },
                                label = "补充回复",
                                placeholder = replyTarget?.authorName?.let { "回复 @$it…" } ?: "补充信息或回复讨论…",
                                singleLine = false,
                                minLines = 2,
                                enabled = !state.submitting && !state.closing,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SapPrimaryButton(
                                label = "发布回复",
                                onClick = { if (reply.isNotBlank()) showReplyConfirm = true },
                                enabled = reply.isNotBlank() && !state.closing,
                                loadingLabel = if (state.submitting) "发布中…" else null,
                                modifier = Modifier.align(Alignment.End).padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    if (showReplyConfirm) {
        SapConfirmDialog(
            title = "发布回复",
            message = replyTarget?.authorName?.let { "将回复 @$it，内容会展示在其回复下方，确定发布？" }
                ?: "回复将展示在此 Issue 的共享时间线中，确定发布？",
            confirmLabel = "发布",
            onDismiss = { showReplyConfirm = false },
            onConfirm = {
                showReplyConfirm = false
                onComment(reply, replyTarget?.id)
            },
        )
    }
    if (showCloseConfirm && issue != null) {
        SapConfirmDialog(
            title = "关闭 Issue #${issue.id}",
            message = "关闭后不能继续回复，但不会删除反馈正文、图片或讨论记录。确定关闭？",
            confirmLabel = "确认关闭",
            destructive = true,
            onDismiss = { if (!state.closing) showCloseConfirm = false },
            onConfirm = {
                showCloseConfirm = false
                onClose()
            },
        )
    }
    previewImage?.let { url ->
        AlertDialog(
            onDismissRequest = { previewImage = null },
            title = { Text("反馈图片") },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "反馈图片大图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 560.dp),
                )
            },
            confirmButton = { TextButton(onClick = { previewImage = null }) { Text("关闭") } },
        )
    }
}

@Composable
private fun CommentThreadCard(
    thread: FeedbackCommentThread,
    visibleReplies: Int,
    canReply: Boolean,
    onReply: (FeedbackCommentDto) -> Unit,
    onShowMore: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        CommentCard(thread.root, nested = false, canReply = canReply, onReply = onReply)
        if (thread.replies.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                thread.replies.take(visibleReplies).forEach { reply ->
                    CommentCard(reply, nested = true, canReply = canReply, onReply = onReply)
                }
                if (visibleReplies < thread.replies.size) {
                    TextButton(onClick = onShowMore) {
                        Text("展开更多回复（剩余 ${thread.replies.size - visibleReplies} 条）")
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentCard(
    comment: FeedbackCommentDto,
    nested: Boolean,
    canReply: Boolean,
    onReply: (FeedbackCommentDto) -> Unit,
) {
    val background = if (comment.adminReply) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    else if (nested) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    else MaterialTheme.colorScheme.surface
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(if (nested) 10.dp else 12.dp))
            .background(background).padding(if (nested) 12.dp else 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(if (nested) 28.dp else 32.dp).clip(CircleShape).background(
                    if (comment.adminReply) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondaryContainer,
                ),
                contentAlignment = Alignment.Center,
            ) {
                val avatar = comment.authorAvatar?.takeIf { it.startsWith("http") }
                if (avatar != null) {
                    AsyncImage(
                        model = avatar,
                        contentDescription = "${comment.authorName ?: "用户"}的头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        (comment.authorName ?: "用").take(1),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (comment.adminReply) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        comment.authorName ?: "用户",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    if (comment.adminReply) {
                        CommentRolePill("维护者", maintainer = true)
                    }
                    if (comment.questioner) {
                        CommentRolePill("提问者", maintainer = false)
                    }
                }
                Text(
                    shortDate(comment.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(comment.content, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
        if (canReply) {
            TextButton(
                onClick = { onReply(comment) },
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
            ) {
                Text("回复", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun CommentRolePill(text: String, maintainer: Boolean) {
    val background = if (maintainer) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.secondaryContainer
    val foreground = if (maintainer) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSecondaryContainer
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(background).padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = foreground)
    }
}

internal data class FeedbackCommentThread(
    val root: FeedbackCommentDto,
    val replies: List<FeedbackCommentDto>,
)

internal const val FEEDBACK_REPLY_PAGE_SIZE = 5

/** 将后端的一层 parentId 时间线分组；父回复缺失时保留为根回复，避免历史数据消失。 */
internal fun feedbackCommentThreads(comments: List<FeedbackCommentDto>): List<FeedbackCommentThread> {
    val rootIds = comments.asSequence().filter { it.parentId == null }.map { it.id }.toSet()
    val roots = comments.filter { it.parentId == null || it.parentId !in rootIds }
    val replies = comments.filter { it.parentId in rootIds }.groupBy { it.parentId }
    return roots.map { root -> FeedbackCommentThread(root, replies[root.id].orEmpty()) }
}

internal fun nextVisibleReplyCount(current: Int, total: Int): Int =
    (current.coerceAtLeast(0) + FEEDBACK_REPLY_PAGE_SIZE).coerceAtMost(total.coerceAtLeast(0))

@Composable
private fun FeedbackTopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    SapTopBar(title, onBack = onBack, actions = { action() })
}

@Composable
private fun StatusPill(status: String) {
    val open = status == "OPEN"
    val tone = feedbackStatusTone(status, MaterialTheme.colorScheme)
    Box(
        Modifier.clip(RoundedCornerShape(999.dp)).background(tone.container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(if (open) "开放" else "已关闭", style = MaterialTheme.typography.labelMedium, color = tone.content)
    }
}

@Composable
private fun CategoryPill(text: String, category: String, modifier: Modifier = Modifier) {
    val tone = feedbackCategoryTone(category, MaterialTheme.colorScheme)
    Box(
        modifier.clip(RoundedCornerShape(999.dp)).background(tone.container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = tone.content)
    }
}

@Composable
private fun EmptyOrError(message: String, action: String?, onClick: (() -> Unit)?) {
    SapStateContent(
        title = message,
        state = if (onClick == null) SapContentState.Empty else SapContentState.Error,
        actionLabel = action ?: "重试",
        onAction = onClick,
    )
}

private fun shortDate(value: String?): String {
    if (value.isNullOrBlank()) return "-"
    return value.replace('T', ' ').take(16)
}

private fun formatDate(value: String?): String = shortDate(value)

/** 把 Photo Picker 授予的临时 URI 读取成待上传数据；不扫描相册，也不保留额外媒体权限。 */
private suspend fun prepareFeedbackImages(
    context: Context,
    uris: List<Uri>,
): List<SelectedFeedbackImage> = withContext(Dispatchers.IO) {
    uris.mapIndexed { index, uri ->
        val mime = context.contentResolver.getType(uri)?.lowercase()
            ?: throw IllegalArgumentException("无法识别所选图片格式")
        val extension = when (mime) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> throw IllegalArgumentException("仅支持 JPG、PNG、GIF 或 WebP 图片")
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("无法读取所选图片")
        val bytes = input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_FEEDBACK_IMAGE_BYTES) {
                    throw IllegalArgumentException("单张图片不能超过 8MB")
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        if (bytes.isEmpty()) throw IllegalArgumentException("所选图片内容为空")
        SelectedFeedbackImage(
            uri = uri,
            upload = FeedbackImageUpload(
                bytes = bytes,
                filename = "feedback_${System.currentTimeMillis()}_${index + 1}.$extension",
                mediaType = if (mime == "image/jpg") "image/jpeg" else mime,
            ),
        )
    }
}
