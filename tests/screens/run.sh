. /home/claude/k/env.sh; . /home/claude/k/h/env.sh; H=$K/h; cd $H
A=$HCP:$K/lib-maplibre.jar:$(ls $K/lib/*.jar | grep -v annotations-13 | tr '\n' ':')
if [ -z "$SKIP" ]; then
rm -rf $H/app $H/t; mkdir -p $H/app $H/t
S=/home/claude/naksha/app/src/main/java/app/naksha
kotlinc -no-stdlib -no-reflect -jvm-target 17 -nowarn -cp $H/cls:$K/br:$A -d $H/t $S/core/*.kt $S/ui/{Icons,Kit,Sheet,MapHost,Draw,Shell,Pop,Pages,Travel,More,Rail,Day,Fix,Hub,Track,Trek,Warn,Things,Own}.kt $S/net/{Http,Services,Saver,Local,Osm,Live,Dem,Trails,Warn,Around,Things,Villages,Latest}.kt $S/nav/Trip.kt $S/store/{Streets,Treks,Backup}.kt $H/shadow/*.kt $H/shadow/mapnet/*.kt $H/src/*.kt 2>&1 | grep -A3 error | head -${LINES_:-40}
fi
java -Xmx2g --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED -Djava.awt.headless=true -Dplatform.dir=$E/ll2 -Dnative.lib.path=$E/ll2/data/linux/lib64 -Dfont.dir=$E/ll2/data/fonts -Dicu.data.path=$(ls $E/ll2/data/icu/*.dat | head -1) -Dhyphen.data.dir=$E/ll2/data/hyphen-data -Dkeyboard.dir=$E/ll2/data/keyboards -cp $H/t:$H/cls:$K/br:$A MainKt "$@" 2>&1 | grep -v Picked
