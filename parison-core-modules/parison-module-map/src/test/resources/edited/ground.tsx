<?xml version="1.0" encoding="UTF-8"?>
<tileset version="1.10" tiledversion="1.11.1" name="ground" tilewidth="16" tileheight="16" tilecount="256" columns="16">
 <image source="../map-assets/ground.png" width="256" height="256"/>
 <tile id="0">
  <animation>
   <frame tileid="0" duration="140"/>
   <frame tileid="1" duration="90"/>
  </animation>
 </tile>
 <tile id="5" type="Grass" probability="0.5">
  <properties>
   <property name="speed" type="float" value="1.5"/>
  </properties>
 </tile>
 <wangsets>
  <wangset name="Paths" type="corner" tile="-1">
   <wangcolor name="Dirt" color="#ff0000" tile="-1" probability="1"/>
   <wangcolor name="Sand" color="#00ff00" tile="-1" probability="1"/>
   <wangtile tileid="16" wangid="0,1,0,1,0,1,0,1"/>
   <wangtile tileid="17" wangid="0,1,0,2,0,1,0,0"/>
  </wangset>
 </wangsets>
</tileset>
