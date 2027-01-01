package cn.jianzhang

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

class MainActivity: ComponentActivity() {
    private val journal by viewModels<Journal>()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SideEffect {
                if(journal.online || journal.screen.name=="login")window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            MaterialTheme(colorScheme=lightColorScheme(
                primary=Ink,secondary=Brass,onPrimary=Color.White,background=PageTint,
                surface=Paper,onSurface=Ink,onBackground=Ink,error=Rust,
                primaryContainer=Color(0xFFD7E8E7),onPrimaryContainer=Ink,
                secondaryContainer=Color(0xFFD7E8E7),onSecondaryContainer=Ink
            )){
                Archive(journal)
            }
        }
    }
}

private val writeRoutes=setOf("edit","fragments","topics","topic","compare","settings","drafts","session","history","events","export")
@Composable private fun Archive(j:Journal){
    val resolver=LocalContext.current.contentResolver
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        val uri=result.data?.data
        if(result.resultCode==android.app.Activity.RESULT_OK && uri!=null && uri.scheme=="content")
            j.saveDocument{resolver.openOutputStream(uri,"wt")}
        else j.saveDocument(null)
    }
    LaunchedEffect(j.file) {
        j.file?.let{target->
            if(!j.fileLaunched){
                j.fileLaunched=true
                try {
                    launcher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type=target.mime
                        putExtra(Intent.EXTRA_TITLE,target.name)
                    })
                }catch(e:android.content.ActivityNotFoundException){j.saveDocument(null);j.message("设备上没有可用的文件管理器。")}
            }
        }
    }
    BackHandler(j.screen.name!="cover"){j.back()}
    key(j.accountKey){
        val marks=rememberSaveableStateHolder()
        val snackbar=remember{SnackbarHostState()}
        val routes=remember{mutableSetOf<String>()}
        val current=j.screen
        LaunchedEffect(current.route) {
            val live=j.stack.map{it.route}.toSet()+current.route
            for(key in routes-live){marks.removeState(key);routes.remove(key)}
            routes.add(current.route)
        }
        LaunchedEffect(j.feedback){
            val next=j.feedback
            if(next.isNotEmpty()){
                snackbar.showSnackbar(next,duration=SnackbarDuration.Short)
                if(j.feedback==next)j.message("")
            }
        }
        // Reserve space while feedback is visible so the last action remains tappable.
        Column(Modifier.fillMaxSize().background(if(current.name=="photo")Color.Black else PageTint)
            .safeDrawingPadding().imePadding()){
            Column(Modifier.fillMaxWidth().weight(1f)){
                if(j.writeLocked)TextButton(onClick=j::reload){Text("核对上次操作，重新读取服务器")}
                AnimatedContent(targetState=current,contentKey={it.route},label="书页",
                    transitionSpec={
                        val enter=when(targetState.name){
                            "photo","entries" -> scaleIn(tween(240),initialScale=.94f)
                            "edit","filters","drafts" -> slideInVertically(tween(270)){it/4}
                            "review" -> slideInVertically(tween(300)){it/12}
                            "timeline" -> slideInHorizontally(tween(310)){it/2}
                            else -> slideInHorizontally(tween(230)){it/10}
                        }
                        (enter+fadeIn(tween(210))) togetherWith fadeOut(tween(180))
                    }
                ){ p->
                    marks.SaveableStateProvider(p.route){
                        if(p.name in writeRoutes)Writing(j,p) else Reading(j,p)
                    }
                }
            }
            SnackbarHost(snackbar,modifier=Modifier.align(Alignment.CenterHorizontally))
        }
    }
    j.confirm?.let{question->
        AlertDialog(onDismissRequest=j::dismiss,text={Text(question.text)},
            confirmButton={TextButton(onClick={j.dismiss();question.proceed()}){Text("确认")}},
            dismissButton={TextButton(onClick=j::dismiss){Text("取消")}})
    }
    if(j.busy)Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false)){
        Surface(shape=MaterialTheme.shapes.large){Row(Modifier.padding(24.dp),verticalAlignment=Alignment.CenterVertically){
            CircularProgressIndicator(Modifier.size(24.dp));Spacer(Modifier.width(16.dp));Text("正在同步…")
        }}
    }
}
