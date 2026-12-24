package ps.reso.instaeclipse.ui.seekbar;
/** Writes every character ring, small ring and chat program (as the app builds them) to <dir>/<id>-<ring|small|chat>.agsl. Used by convert_characters.py. */
import java.nio.file.*;
public class DumpScenes { public static void main(String[] a) throws Exception { Path out=Paths.get(a[0]);
 for(int i=1;i<=45;i++){ String[] k={"ring","small","chat"}; String[] s={SceneShaders.ring(i),SceneShaders.ringSmall(i),SceneShaders.chat(i)};
  for(int j=0;j<3;j++) if(s[j]!=null) Files.writeString(out.resolve(i+"-"+k[j]+".agsl"), s[j]); } } }
