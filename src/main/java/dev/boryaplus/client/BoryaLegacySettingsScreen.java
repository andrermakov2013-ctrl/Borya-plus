package dev.boryaplus.client;

import net.donila.friend.mind.Settings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Restores the original McFriend behavior settings in an in-game menu. */
public final class BoryaLegacySettingsScreen extends Screen {
    private static final int W=374, H=253;
    private static final ResourceLocation FRAME=ResourceLocation.fromNamespaceAndPath("boryaplus","textures/gui/okno/borya_window_frame.png");
    private static final ResourceLocation PLAQUE=ResourceLocation.fromNamespaceAndPath("boryaplus","textures/gui/okno/borya_window_plaque.png");
    private final Screen parent;
    private final Settings c=Settings.get();
    private final Button[] rows=new Button[9];
    public BoryaLegacySettingsScreen(Screen parent){super(Component.literal("Старые настройки Бори"));this.parent=parent;}
    @Override protected void init(){
        int x=(width-W)/2,y=(height-H)/2;
        for(int i=0;i<9;i++){final int n=i;rows[i]=addRenderableWidget(Button.builder(Component.literal(""),b->{switch(n){
            case 0 -> c.explain=!c.explain;
            case 1 -> c.showPaths=!c.showPaths;
            case 2 -> c.lay=!c.lay;
            case 3 -> c.panelOpen=!c.panelOpen;
            case 4 -> c.layPause=c.layPause>=40?0:c.layPause+1;
            case 5 -> c.ownLoading=c.ownLoading()>=10?2:c.ownLoading()+1;
            case 6 -> c.hearingRange=c.hearingRange>=64?4:c.hearingRange+4;
            case 7 -> c.pickupReach=c.pickupReach()>=8?0:c.pickupReach()+0.5;
            case 8 -> c.talkPause=c.talkPause>=200?0:c.talkPause+5;
        }c.save();refresh();}).bounds(x+25,y+58+i*16,324,15).build());}
        addRenderableWidget(Button.builder(Component.literal("Назад"),b->minecraft.setScreen(parent)).bounds(x+249,y+207,100,20).build());
        refresh();
    }
    private void refresh(){
        rows[0].setMessage(Component.literal("Объяснять действия: "+(c.explain?"вкл":"выкл")));
        rows[1].setMessage(Component.literal("Показывать пути: "+(c.showPaths?"вкл":"выкл")));
        rows[2].setMessage(Component.literal("Разрешить отдых лёжа: "+(c.lay?"вкл":"выкл")));
        rows[3].setMessage(Component.literal("Панель Бори: "+(c.panelOpen?"вкл":"выкл")));
        rows[4].setMessage(Component.literal("Пауза отдыха: "+c.layPause+" сек. (нажми для изменения)"));
        rows[5].setMessage(Component.literal("Загрузка своих вещей: "+c.ownLoading()));
        rows[6].setMessage(Component.literal("Дальность слуха: "+c.hearingRange+" блоков"));
        rows[7].setMessage(Component.literal("Дальность подбора: "+c.pickupReach()+" блоков"));
        rows[8].setMessage(Component.literal("Пауза речи: "+c.talkPause+" сек."));
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float p){}
    @Override public void render(GuiGraphics g,int mx,int my,float p){int x=(width-W)/2,y=(height-H)/2;g.fill(0,0,width,height,0xFF101010);g.fill(x,y,x+W,y+H,0xFF242424);g.blit(FRAME,x,y,0,0,W,H,W,H);g.blit(PLAQUE,x+145,y-5,0,0,84,26,84,26);g.drawCenteredString(font,"Старые настройки Бори",width/2,y+13,0xFFFFFFFF);g.drawCenteredString(font,"Оригинальные параметры McFriend",width/2,y+43,0xFFE2D8C8);super.render(g,mx,my,p);}
    @Override public boolean isPauseScreen(){return false;}
}